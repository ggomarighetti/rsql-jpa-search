package io.github.ggomarighetti.rsqljpasearch.rsql.backend.perplexhub;

import cz.jirutka.rsql.parser.ast.AndNode;
import cz.jirutka.rsql.parser.ast.ComparisonNode;
import cz.jirutka.rsql.parser.ast.Node;
import cz.jirutka.rsql.parser.ast.OrNode;
import io.github.ggomarighetti.rsqljpasearch.definition.SearchField;
import io.github.ggomarighetti.rsqljpasearch.exception.SearchDefinitionValidationException;
import io.github.ggomarighetti.rsqljpasearch.rsql.backend.RsqlBackendAdapter;
import io.github.ggomarighetti.rsqljpasearch.rsql.backend.RsqlBackendValidationContext;
import io.github.ggomarighetti.rsqljpasearch.rsql.jpa.RsqlJpaOperatorBinding;
import io.github.ggomarighetti.rsqljpasearch.rsql.jpa.RsqlJpaOperatorRegistry;
import io.github.ggomarighetti.rsqljpasearch.rsql.jpa.RsqlJpaPredicateContext;
import io.github.ggomarighetti.rsqljpasearch.rsql.jpa.RsqlJpaPredicateFactory;
import io.github.ggomarighetti.rsqljpasearch.rsql.metadata.DefaultRsqlOperatorDescriptors;
import io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperator;
import io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators;
import io.github.ggomarighetti.rsqljpasearch.rsql.metadata.RsqlOperatorDescriptor;
import io.github.ggomarighetti.rsqljpasearch.rsql.metadata.RsqlOperatorRegistry;
import io.github.ggomarighetti.rsqljpasearch.rsql.RsqlCompilationRequest;
import io.github.perplexhub.rsql.ConversionException;
import io.github.perplexhub.rsql.JsonbConfiguration;
import io.github.perplexhub.rsql.RSQLCustomPredicate;
import io.github.perplexhub.rsql.RSQLCustomPredicateInput;
import io.github.perplexhub.rsql.RSQLJPAPredicateConverter;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.List;
import java.util.Objects;
import org.springframework.data.jpa.domain.Specification;

/** Built-in RSQL backend implemented with Perplexhub's JPA predicate converter. */
public final class PerplexhubRsqlBackendAdapter implements RsqlBackendAdapter {
    private static final Set<RsqlOperator> NULL_CHECKS = Set.of(RsqlOperators.IS_NULL, RsqlOperators.NOT_NULL);
    private static final Map<RsqlOperator, RsqlOperator> NEGATIONS = Map.of(
            RsqlOperators.NOT_EQUAL, RsqlOperators.EQUAL,
            RsqlOperators.NOT_IN, RsqlOperators.IN,
            RsqlOperators.NOT_LIKE, RsqlOperators.LIKE,
            RsqlOperators.IGNORE_CASE_NOT_LIKE, RsqlOperators.IGNORE_CASE_LIKE,
            RsqlOperators.NOT_BETWEEN, RsqlOperators.BETWEEN);
    // Perplexhub joins many-to-one and many-to-many paths with INNER unless hinted, which
    // drops rows that another OR branch or an IS NULL check on the relation still matches.
    private static final Map<String, JoinType> LEFT_JOINS = new HashMap<>() {
        @Override
        public boolean containsKey(Object key) {
            return true;
        }

        @Override
        public JoinType get(Object key) {
            return JoinType.LEFT;
        }
    };

    private final PerplexhubRsqlBackendOptions options;

    /** Creates the adapter with {@link PerplexhubRsqlBackendOptions#defaults()}. */
    public PerplexhubRsqlBackendAdapter() {
        this(PerplexhubRsqlBackendOptions.defaults());
    }

    /**
     * Creates an adapter with explicit options.
     *
     * @param options immutable backend options
     */
    public PerplexhubRsqlBackendAdapter(PerplexhubRsqlBackendOptions options) {
        this.options = Objects.requireNonNull(options, "options must not be null");
    }

    @Override
    public <T> Specification<T> compile(RsqlCompilationRequest<T> request) {
        return (root, query, criteriaBuilder) -> {
            if (request.distinct() && duplicatesToManyMatches()) {
                query.distinct(true);
            }
            PredicateContext context = new PredicateContext(
                    request,
                    root,
                    query,
                    criteriaBuilder,
                    options.toManySubqueries(),
                    customPredicates(request.operators(), request.jpaOperators()));
            return context.predicate(request.ast().node());
        };
    }

    @Override
    public boolean wildcardEquality() {
        return !options.strictEquality();
    }

    @Override
    public boolean duplicatesToManyMatches() {
        return !options.toManySubqueries();
    }

    @Override
    public void validate(RsqlBackendValidationContext context) {
        for (RsqlOperator operator : context.definition().filteringOperators()) {
            RsqlOperatorDescriptor descriptor = context.operators().require(operator);
            boolean custom = context.jpaOperators().predicate(operator).isPresent();
            if (!DefaultRsqlOperatorDescriptors.isDefault(operator) && !custom) {
                throw new SearchDefinitionValidationException(
                        SearchDefinitionValidationException.RSQL_OPERATOR_NOT_EXECUTABLE,
                        "operator '%s' is registered but has no Perplexhub JPA predicate".formatted(operator));
            }
            if (custom && descriptor.argumentType().isEmpty()) {
                throw new SearchDefinitionValidationException(
                        SearchDefinitionValidationException.RSQL_OPERATOR_TYPE_MISMATCH,
                        "custom operator '%s' must declare an argument type".formatted(operator));
            }
            if (custom
                    && !Comparable.class.isAssignableFrom(descriptor.argumentType().orElseThrow())) {
                throw new SearchDefinitionValidationException(
                        SearchDefinitionValidationException.RSQL_OPERATOR_TYPE_MISMATCH,
                        "custom operator '%s' must declare a Comparable argument type for the Perplexhub backend"
                                .formatted(operator));
            }
        }
    }

    private List<RSQLCustomPredicate<?>> customPredicates(
            RsqlOperatorRegistry operators,
            RsqlJpaOperatorRegistry jpaOperators) {
        List<RSQLCustomPredicate<?>> predicates = new ArrayList<>();
        // Application bindings go first: Perplexhub keeps the first predicate of an operator.
        for (RsqlJpaOperatorBinding binding : jpaOperators.bindings()) {
            predicates.add(customPredicate(
                    operators.require(binding.operator()),
                    binding.predicateFactory()));
        }
        if (options.explicitLikeWildcards()) {
            addLike(predicates, operators, RsqlOperators.LIKE, false, false);
            addLike(predicates, operators, RsqlOperators.NOT_LIKE, false, true);
            addLike(predicates, operators, RsqlOperators.IGNORE_CASE_LIKE, true, false);
            addLike(predicates, operators, RsqlOperators.IGNORE_CASE_NOT_LIKE, true, true);
        }
        return predicates;
    }

    private void addLike(
            List<RSQLCustomPredicate<?>> predicates,
            RsqlOperatorRegistry operators,
            RsqlOperator operator,
            boolean ignoreCase,
            boolean negated) {
        char escape = options.likeEscapeCharacter() != null ? options.likeEscapeCharacter() : '\\';
        operators.descriptor(operator).ifPresent(descriptor -> predicates.add(new RSQLCustomPredicate<>(
                descriptor.comparisonOperator(),
                String.class,
                input -> {
                    CriteriaBuilder builder = input.getCriteriaBuilder();
                    Expression<String> text = input.getPath().as(String.class);
                    String pattern = likePattern(String.valueOf(input.getArguments().get(0)), escape);
                    Predicate like = ignoreCase
                            ? builder.like(builder.upper(text), pattern.toUpperCase(Locale.ROOT), escape)
                            : builder.like(text, pattern, escape);
                    return negated ? builder.not(like) : like;
                })));
    }

    /**
     * Translates the argument syntax checked by the text pattern limits to SQL LIKE:
     * {@code *} and {@code %} match any text, {@code \} makes the next character literal
     * and everything else, including {@code _}, matches itself.
     */
    static String likePattern(String argument, char escape) {
        StringBuilder pattern = new StringBuilder(argument.length() + 4);
        boolean literal = false;
        for (int index = 0; index < argument.length(); index++) {
            char current = argument.charAt(index);
            if (!literal && current == '\\' && index + 1 < argument.length()) {
                literal = true;
            } else if (!literal && (current == '*' || current == '%')) {
                pattern.append('%');
            } else {
                if (current == '%' || current == '_' || current == escape) {
                    pattern.append(escape);
                }
                pattern.append(current);
                literal = false;
            }
        }
        return pattern.toString();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RSQLCustomPredicate<?> customPredicate(
            RsqlOperatorDescriptor descriptor,
            RsqlJpaPredicateFactory factory) {
        Class<? extends Comparable<?>> type = comparableType(descriptor.argumentType().orElse(String.class));
        Function<RSQLCustomPredicateInput, Predicate> converter =
                input -> factory.toPredicate(context(input, descriptor.operator()));
        return new RSQLCustomPredicate(
                descriptor.comparisonOperator(),
                type,
                converter);
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Comparable<?>> comparableType(Class<?> type) {
        return (Class<? extends Comparable<?>>) type.asSubclass(Comparable.class);
    }

    private static RsqlJpaPredicateContext<?, ?, ?, ?, ?> context(RSQLCustomPredicateInput input, RsqlOperator operator) {
        return new RsqlJpaPredicateContext<>(
                input.getCriteriaBuilder(),
                input.getPath(),
                input.getAttribute(),
                input.getArguments(),
                input.getRoot(),
                operator);
    }

    private final class PredicateContext {
        private final RsqlCompilationRequest<?> request;
        private final Root<?> root;
        private final CriteriaQuery<?> query;
        private final CriteriaBuilder criteriaBuilder;
        private final boolean toManySubqueries;
        private final Map<Class<?>, From<?, ?>> roots = new LinkedHashMap<>();
        private final Map<Class<?>, RSQLJPAPredicateConverter> converters = new LinkedHashMap<>();
        private final List<RSQLCustomPredicate<?>> customPredicates;

        private PredicateContext(
                RsqlCompilationRequest<?> request,
                Root<?> root,
                CriteriaQuery<?> query,
                CriteriaBuilder criteriaBuilder,
                boolean toManySubqueries,
                List<RSQLCustomPredicate<?>> customPredicates) {
            this.request = request;
            this.root = root;
            this.query = query;
            this.criteriaBuilder = criteriaBuilder;
            this.toManySubqueries = toManySubqueries;
            this.roots.put(request.definition().entity(), root);
            this.customPredicates = customPredicates;
        }

        private Predicate predicate(Node node) {
            if (node instanceof ComparisonNode comparison) {
                SearchField<?> field = request.definition()
                        .field(comparison.getSelector())
                        .orElseThrow(() -> new IllegalStateException(
                                "validated selector '%s' is missing".formatted(comparison.getSelector())));
                RsqlOperator operator = request.operators()
                        .descriptor(comparison.getOperator())
                        .map(RsqlOperatorDescriptor::operator)
                        .orElse(null);
                if (toManySubqueries && field.filtering().requiresDistinct()) {
                    return toManyPredicate(comparison, NEGATIONS.get(operator));
                }
                Class<?> rootType = field.subtype().orElse(request.definition().entity());
                From<?, ?> comparisonRoot = roots.computeIfAbsent(rootType, this::treatedRoot);
                RSQLJPAPredicateConverter converter =
                        converters.computeIfAbsent(rootType, ignored -> converter());
                // Perplexhub maps a selector twice, so a path that is also the selector of
                // another field would end on that field's column: give it the final path.
                Predicate predicate = accept(
                        comparison.withSelector(field.filtering().path()), converter, comparisonRoot);
                return isFalseNullCheck(operator, comparison) ? criteriaBuilder.not(predicate) : predicate;
            }
            if (node instanceof AndNode andNode) {
                return criteriaBuilder.and(andNode.getChildren().stream()
                        .map(this::predicate)
                        .toArray(Predicate[]::new));
            }
            if (node instanceof OrNode orNode) {
                return criteriaBuilder.or(orNode.getChildren().stream()
                        .map(this::predicate)
                        .toArray(Predicate[]::new));
            }
            throw new IllegalArgumentException(
                    "Unsupported validated RSQL AST node '%s'".formatted(node.getClass().getName()));
        }

        // Perplexhub ignores the argument of null checks, so "=isnull=false" would run as IS NULL.
        private boolean isFalseNullCheck(RsqlOperator operator, ComparisonNode comparison) {
            return NULL_CHECKS.contains(operator)
                    && comparison.getArguments().size() == 1
                    && "false".equalsIgnoreCase(comparison.getArguments().get(0));
        }

        private Predicate toManyPredicate(ComparisonNode comparison, RsqlOperator negationOf) {
            // A negated operator means "no element matches", so it runs as NOT EXISTS of its
            // positive operator, which the registry must keep. Negating the predicate instead
            // is not an option: Hibernate drops the double negation of "!=".
            ComparisonNode positive = negationOf == null
                    ? comparison
                    : comparison.withOperator(request.operators().require(negationOf).comparisonOperator());
            Subquery<Integer> subquery = query.subquery(Integer.class);
            Root<?> element = subquery.from(request.definition().entity());
            subquery.select(criteriaBuilder.literal(1)).where(
                    criteriaBuilder.equal(element, root),
                    new PredicateContext(request, element, query, criteriaBuilder, false, customPredicates)
                            .predicate(positive));
            Predicate exists = criteriaBuilder.exists(subquery);
            return negationOf == null ? exists : criteriaBuilder.not(exists);
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private From<?, ?> treatedRoot(Class<?> subtype) {
            return criteriaBuilder.treat((Root) root, (Class) subtype);
        }

        private RSQLJPAPredicateConverter converter() {
            return new RSQLJPAPredicateConverter(
                    criteriaBuilder,
                    Map.of(),
                    customPredicates,
                    LEFT_JOINS,
                    null,
                    null,
                    options.strictEquality(),
                    options.likeEscapeCharacter(),
                    JsonbConfiguration.DEFAULT,
                    request.conversionService());
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private Predicate accept(
                ComparisonNode comparison,
                RSQLJPAPredicateConverter converter,
                From<?, ?> root) {
            try {
                return (Predicate) comparison.accept(converter, root);
            } catch (ConversionException exception) {
                // The one Perplexhub failure caused by the request value: keep it a client error.
                throw new IllegalArgumentException(exception.getMessage(), exception);
            }
        }
    }
}
