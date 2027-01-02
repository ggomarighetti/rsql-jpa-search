package io.github.ggomarighetti.rsqljpasearch.rsql.backend.perplexhub;

import io.github.ggomarighetti.rsqljpasearch.rsql.backend.perplexhub.PerplexhubRsqlEngines;
import cz.jirutka.rsql.parser.ast.Node;
import cz.jirutka.rsql.parser.ast.RSQLVisitor;
import io.github.ggomarighetti.rsqljpasearch.definition.SearchDefinition;
import io.github.ggomarighetti.rsqljpasearch.rsql.RsqlAst;
import io.github.ggomarighetti.rsqljpasearch.rsql.RsqlCompilationRequest;
import io.github.ggomarighetti.rsqljpasearch.rsql.backend.RsqlBackendValidationContext;
import io.github.ggomarighetti.rsqljpasearch.rsql.engine.SearchRsqlEngine;
import io.github.ggomarighetti.rsqljpasearch.rsql.metadata.RsqlOperatorDescriptor;
import io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperator;
import io.github.ggomarighetti.rsqljpasearch.unit.TestTypes;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;

import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.EQUAL;
import static io.github.ggomarighetti.rsqljpasearch.unit.ExceptionAssertions.thrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerplexhubRsqlBackendAdapterTest {
    private static final RsqlOperator CUSTOM = RsqlOperator.of("CUSTOM");

    private final PerplexhubRsqlBackendAdapter adapter = new PerplexhubRsqlBackendAdapter();
    private final SearchRsqlEngine engine = PerplexhubRsqlEngines.defaults();

    @Test
    void translatesExplicitWildcardsToLikePatterns() {
        assertEquals("abc%", PerplexhubRsqlBackendAdapter.likePattern("abc*", '\\'));
        assertEquals("%abc%", PerplexhubRsqlBackendAdapter.likePattern("%abc*", '\\'));
        assertEquals("a\\_c", PerplexhubRsqlBackendAdapter.likePattern("a_c", '\\'));
        assertEquals("100\\%*", PerplexhubRsqlBackendAdapter.likePattern("100\\%\\*", '\\'));
        assertEquals("a\\\\b\\\\", PerplexhubRsqlBackendAdapter.likePattern("a\\\\b\\", '\\'));
        assertEquals("a!!b!_%", PerplexhubRsqlBackendAdapter.likePattern("a!b_*", '!'));
    }

    @Test
    void optionsReportBackendCapabilities() {
        PerplexhubRsqlBackendAdapter optIn = new PerplexhubRsqlBackendAdapter(PerplexhubRsqlBackendOptions.builder()
                .strictEquality(false)
                .explicitLikeWildcards(true)
                .toManySubqueries(true)
                .build());

        assertFalse(adapter.wildcardEquality());
        assertTrue(adapter.duplicatesToManyMatches());
        assertFalse(PerplexhubRsqlBackendOptions.defaults().explicitLikeWildcards());
        assertFalse(PerplexhubRsqlBackendOptions.defaults().toManySubqueries());
        assertTrue(optIn.wildcardEquality());
        assertFalse(optIn.duplicatesToManyMatches());
    }

    @Test
    void acceptsDefaultOperatorsAndCustomOperatorsWithAPredicate() {
        SearchRsqlEngine custom = customOperatorEngine();
        SearchDefinition<TestTypes.Product> definition = SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> fields.add("email", String.class)
                        .filterable(filter -> filter.allow(EQUAL).allow(CUSTOM, String.class, rules -> {})))
                .build();

        assertDoesNotThrow(() -> adapter.validate(new RsqlBackendValidationContext(
                definition,
                custom.operators(),
                custom.jpaOperators(),
                custom.conversionService())));
    }

    @Test
    void registersApplicationAndLikePredicatesBeforeReadingTheAst() throws Exception {
        SearchRsqlEngine custom = customOperatorEngine();
        RsqlCompilationRequest<TestTypes.Product> request = new RsqlCompilationRequest<>(
                "email==value",
                ast(new UnsupportedNode()),
                SearchDefinition.builder().entity(TestTypes.Product.class)
                        .fields(fields -> fields.add("email", String.class)
                                .filterable(filter -> filter.allow(EQUAL)))
                        .build(),
                false,
                ApplicationConversionService.getSharedInstance(),
                custom.operators(),
                custom.jpaOperators());

        for (Character escape : new Character[] {null, '!'}) {
            PerplexhubRsqlBackendAdapter explicitLike = new PerplexhubRsqlBackendAdapter(
                    PerplexhubRsqlBackendOptions.builder()
                            .explicitLikeWildcards(true)
                            .likeEscapeCharacter(escape)
                            .build());

            // Reaching the unsupported node means every predicate was registered first.
            assertNotNull(thrownBy(
                    IllegalArgumentException.class,
                    () -> explicitLike.compile(request).toPredicate(root(), query(), criteriaBuilder())));
        }
    }

    @Test
    void leavesDistinctOffWhenToManyFiltersRunAsSubqueries() throws Exception {
        PerplexhubRsqlBackendAdapter subqueries = new PerplexhubRsqlBackendAdapter(
                PerplexhubRsqlBackendOptions.builder().toManySubqueries(true).build());
        SearchDefinition<TestTypes.Product> definition = SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> fields.add("email", String.class)
                        .filterable(filter -> filter.allow(EQUAL)))
                .build();
        RsqlCompilationRequest<TestTypes.Product> request =
                request("email==value", ast(new UnsupportedNode()), definition, true);
        RecordingCriteriaQuery query = new RecordingCriteriaQuery();

        assertNotNull(thrownBy(
                IllegalArgumentException.class,
                () -> subqueries.compile(request).toPredicate(root(), query.proxy(), criteriaBuilder())));

        assertTrue(query.distinctValues.isEmpty());
    }

    private static SearchRsqlEngine customOperatorEngine() {
        return PerplexhubRsqlEngines.builder()
                .operator(
                        RsqlOperatorDescriptor.builder(CUSTOM)
                                .symbol("=custom=")
                                .argumentType(String.class)
                                .build(),
                        context -> null)
                .build();
    }

    @Test
    void rejectsValidatedComparisonWhenSelectorIsMissingFromDefinition() {
        RsqlAst ast = engine.parse("missing==value");
        SearchDefinition<TestTypes.Product> definition = SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> fields.add("email", String.class)
                        .filterable(filter -> filter.allow(EQUAL)))
                .build();
        RsqlCompilationRequest<TestTypes.Product> request = request("missing==value", ast, definition);

        assertNotNull(thrownBy(
                IllegalStateException.class,
                () -> adapter.compile(request).toPredicate(root(), query(), criteriaBuilder())));
    }

    @Test
    void rejectsUnsupportedValidatedAstNodes() throws Exception {
        RsqlAst ast = ast(new UnsupportedNode());
        SearchDefinition<TestTypes.Product> definition = SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> fields.add("email", String.class)
                        .filterable(filter -> filter.allow(EQUAL)))
                .build();
        RsqlCompilationRequest<TestTypes.Product> request = request("email==value", ast, definition);

        assertNotNull(thrownBy(
                IllegalArgumentException.class,
                () -> adapter.compile(request).toPredicate(root(), query(), criteriaBuilder())));
    }

    @Test
    void preservesExistingDistinctWhenRequestDoesNotRequireDistinct() throws Exception {
        RsqlAst ast = ast(new UnsupportedNode());
        SearchDefinition<TestTypes.Product> definition = SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> fields.add("email", String.class)
                        .filterable(filter -> filter.allow(EQUAL)))
                .build();
        RsqlCompilationRequest<TestTypes.Product> request = request("email==value", ast, definition, false);
        RecordingCriteriaQuery query = new RecordingCriteriaQuery();

        assertNotNull(thrownBy(
                IllegalArgumentException.class,
                () -> adapter.compile(request).toPredicate(root(), query.proxy(), criteriaBuilder())));

        assertTrue(query.distinctValues.isEmpty());
    }

    @Test
    void enablesDistinctOnlyWhenRequestRequiresDistinct() throws Exception {
        RsqlAst ast = ast(new UnsupportedNode());
        SearchDefinition<TestTypes.Product> definition = SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> fields.add("email", String.class)
                        .filterable(filter -> filter.allow(EQUAL)))
                .build();
        RsqlCompilationRequest<TestTypes.Product> request = request("email==value", ast, definition, true);
        RecordingCriteriaQuery query = new RecordingCriteriaQuery();

        assertNotNull(thrownBy(
                IllegalArgumentException.class,
                () -> adapter.compile(request).toPredicate(root(), query.proxy(), criteriaBuilder())));

        assertEquals(List.of(true), query.distinctValues);
    }

    private RsqlCompilationRequest<TestTypes.Product> request(
            String rsql,
            RsqlAst ast,
            SearchDefinition<TestTypes.Product> definition) {
        return request(rsql, ast, definition, false);
    }

    private RsqlCompilationRequest<TestTypes.Product> request(
            String rsql,
            RsqlAst ast,
            SearchDefinition<TestTypes.Product> definition,
            boolean distinct) {
        return new RsqlCompilationRequest<>(
                rsql,
                ast,
                definition,
                distinct,
                ApplicationConversionService.getSharedInstance(),
                engine.operators(),
                engine.jpaOperators());
    }

    private static RsqlAst ast(Node node) throws Exception {
        Constructor<RsqlAst> constructor = RsqlAst.class.getDeclaredConstructor(Node.class, List.class);
        constructor.setAccessible(true);
        return constructor.newInstance(node, List.of());
    }

    private static Root<TestTypes.Product> root() {
        return proxy(Root.class, (proxy, method, args) -> defaultValue(method.getReturnType()));
    }

    private static CriteriaQuery<?> query() {
        return proxy(CriteriaQuery.class, (proxy, method, args) -> {
            if ("distinct".equals(method.getName())) {
                return proxy;
            }
            return defaultValue(method.getReturnType());
        });
    }

    private static CriteriaBuilder criteriaBuilder() {
        return proxy(CriteriaBuilder.class, (proxy, method, args) -> defaultValue(method.getReturnType()));
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass().equals(Object.class)) {
                        return switch (method.getName()) {
                            case "toString" -> type.getSimpleName() + " proxy";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> defaultValue(method.getReturnType());
                        };
                    }
                    return handler.invoke(proxy, method, args);
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (boolean.class.equals(type)) {
            return false;
        }
        if (void.class.equals(type)) {
            return null;
        }
        if (char.class.equals(type)) {
            return '\0';
        }
        return 0;
    }

    private static final class RecordingCriteriaQuery {
        private final List<Boolean> distinctValues = new ArrayList<>();

        private CriteriaQuery<?> proxy() {
            return PerplexhubRsqlBackendAdapterTest.proxy(CriteriaQuery.class, (proxy, method, args) -> {
                if ("distinct".equals(method.getName())) {
                    distinctValues.add((Boolean) args[0]);
                    return proxy;
                }
                return defaultValue(method.getReturnType());
            });
        }
    }

    private static final class UnsupportedNode implements Node {
        @Override
        public <R, A> R accept(RSQLVisitor<R, A> visitor, A param) {
            return null;
        }

        @Override
        public <R, A> R accept(RSQLVisitor<R, A> visitor) {
            return null;
        }
    }
}
