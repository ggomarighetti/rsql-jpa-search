package io.github.ggomarighetti.rsqljpasearch.compile;

import io.github.ggomarighetti.rsqljpasearch.definition.SearchDefinition;
import io.github.ggomarighetti.rsqljpasearch.policy.SearchPolicy;
import io.github.ggomarighetti.rsqljpasearch.rsql.RsqlCompilationRequest;
import io.github.ggomarighetti.rsqljpasearch.rsql.backend.RsqlBackendAdapter;
import io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators;
import io.github.ggomarighetti.rsqljpasearch.sort.SearchSorting;
import io.github.ggomarighetti.rsqljpasearch.unit.TestRsqlEngines;
import io.github.ggomarighetti.rsqljpasearch.unit.TestTypes;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import jakarta.persistence.metamodel.SingularAttribute;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchSpecificationSortingTest {
    @Test
    void detectsAndRemovesSortsThatNeedCriteriaSorting() {
        SearchDefinition<TestTypes.Product> definition = definition();
        Pageable pageable = PageRequest.of(2, 25, Sort.by("email", "expiresAt"));

        assertTrue(CriteriaSortApplicator.requiresCriteriaSorting(pageable, definition));
        assertFalse(CriteriaSortApplicator.requiresCriteriaSorting(
                PageRequest.of(2, 25, Sort.by("email")), definition));
        assertTrue(CriteriaSortApplicator.withoutSort(pageable).getSort().isUnsorted());
    }

    @Test
    void appliesTranslatedCriteriaOrdersToNonCountQueriesOnly() {
        SearchDefinition<TestTypes.Product> definition = definition();
        Predicate predicate = proxy(Predicate.class, (proxy, method, args) -> defaultValue(method.getReturnType()));
        Specification<TestTypes.Product> source = (root, query, builder) -> predicate;
        Sort sort = Sort.by(
                Sort.Order.desc("email").ignoreCase().nullsFirst(),
                Sort.Order.asc("expiresAt").nullsLast());
        RecordingCriteriaQuery<TestTypes.Product> contentQuery =
                new RecordingCriteriaQuery<>(TestTypes.Product.class);
        RecordingCriteriaBuilder builder = new RecordingCriteriaBuilder();
        Root<TestTypes.Product> root = namedRoot("root", builder);

        Predicate actual = CriteriaSortApplicator.apply(source, sort, definition)
                .toPredicate(root, contentQuery.proxy(), builder.proxy());

        assertSame(predicate, actual);
        assertEquals(List.of("root.email", "treated.expiresAt"), builder.pathReads);
        assertEquals(List.of(TestTypes.PerishableProduct.class), builder.treatedTypes);
        assertEquals(4, contentQuery.orders.size());
        assertEquals(List.of("asc", "desc", "asc", "asc"), builder.orderCalls);

        RecordingCriteriaQuery<Long> countQuery = new RecordingCriteriaQuery<>(Long.class);
        CriteriaSortApplicator.apply(source, sort, definition)
                .toPredicate(root, countQuery.proxy(), builder.proxy());

        assertTrue(countQuery.orders.isEmpty());

        RecordingCriteriaQuery<Long> primitiveCountQuery = new RecordingCriteriaQuery<>(long.class);
        CriteriaSortApplicator.apply(source, sort, definition)
                .toPredicate(root, primitiveCountQuery.proxy(), builder.proxy());

        assertTrue(primitiveCountQuery.orders.isEmpty());
    }

    @Test
    void appliesNativeNullHandlingAsSingleCriteriaOrder() {
        SearchDefinition<TestTypes.Product> definition = definition();
        Specification<TestTypes.Product> source = (root, query, builder) ->
                proxy(Predicate.class, (proxy, method, args) -> defaultValue(method.getReturnType()));
        RecordingCriteriaQuery<TestTypes.Product> contentQuery =
                new RecordingCriteriaQuery<>(TestTypes.Product.class);
        RecordingCriteriaBuilder builder = new RecordingCriteriaBuilder();

        CriteriaSortApplicator.apply(source, Sort.by(Sort.Order.asc("email")), definition)
                .toPredicate(namedRoot("root", builder), contentQuery.proxy(), builder.proxy());

        assertEquals(1, contentQuery.orders.size());
        assertEquals(List.of("asc"), builder.orderCalls);
    }

    @Test
    void sortsAssociationsThroughLeftJoinsAndReusesExistingOnes() {
        SearchDefinition<TestTypes.Product> definition = SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> {
                    fields.add("categoryName", String.class).path("category.name").sortable();
                    fields.add("customerName", String.class).path("customer.name").sortable();
                })
                .build();
        Specification<TestTypes.Product> sorted = CriteriaSortApplicator.apply(
                (root, query, builder) -> null, Sort.by("categoryName", "customerName"), definition);
        List<String> calls = new ArrayList<>();
        Set<Join<?, ?>> joins = new LinkedHashSet<>();

        sorted.toPredicate(
                joining(Root.class, "root", null, null, joins, calls),
                new RecordingCriteriaQuery<TestTypes.Product>(TestTypes.Product.class).proxy(),
                new RecordingCriteriaBuilder().proxy());

        assertEquals(
                List.of(
                        "root.category",
                        "root left join category",
                        "joined.name",
                        "root.customer",
                        "root.customer.name"),
                calls);

        calls.clear();
        joins.add(joining(Join.class, "other", "customer", JoinType.LEFT, Set.of(), calls));
        joins.add(joining(Join.class, "inner", "category", JoinType.INNER, Set.of(), calls));
        joins.add(joining(Join.class, "existing", "category", JoinType.LEFT, Set.of(), calls));
        sorted.toPredicate(
                joining(Root.class, "root", null, null, joins, calls),
                new RecordingCriteriaQuery<TestTypes.Product>(TestTypes.Product.class).proxy(),
                new RecordingCriteriaBuilder().proxy());

        assertTrue(calls.contains("existing.name"));
        assertFalse(calls.contains("root left join category"));
    }

    @Test
    void keepsOneRowPerEntityWithExistsWhenDistinctConflictsWithTheSort() {
        Predicate filter = proxy(Predicate.class, (proxy, method, args) -> defaultValue(method.getReturnType()));
        List<Boolean> distinctRequests = new ArrayList<>();
        SearchPolicy policy = SearchPolicy.builder().sorting(sorting -> sorting.allowIgnoreCase(true)).build();
        SearchCompiler joining = new SearchCompiler(
                TestRsqlEngines.builder().backend(backend(filter, distinctRequests, true)).build(), policy);
        SearchCompiler subqueries = new SearchCompiler(
                TestRsqlEngines.builder().backend(backend(filter, distinctRequests, false)).build(), policy);
        SearchDefinition<TestTypes.Product> definition = SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> {
                    fields.add("email", String.class).sortable(SearchSorting.Builder::allowIgnoreCase);
                    fields.add("reviewRating", Integer.class)
                            .path("reviews.rating")
                            .filterable(operators -> operators.allow(RsqlOperators.EQUAL));
                })
                .paging()
                .build();
        Pageable plainSort = PageRequest.of(0, 10, Sort.by("email"));
        Pageable ignoreCaseSort = PageRequest.of(0, 10, Sort.by(Sort.Order.asc("email").ignoreCase()));
        RecordingCriteriaBuilder builder = new RecordingCriteriaBuilder();
        Root<TestTypes.Product> root = namedRoot("root", builder);

        assertSame(filter, joining.compile("reviewRating==5", null, plainSort, definition).specification()
                .toPredicate(root, new RecordingCriteriaQuery<TestTypes.Product>(TestTypes.Product.class).proxy(),
                        builder.proxy()));
        assertEquals(List.of(true), distinctRequests);

        distinctRequests.clear();
        assertSame(builder.exists, joining.compile("reviewRating==5", null, ignoreCaseSort, definition)
                .specification()
                .toPredicate(root, new RecordingCriteriaQuery<TestTypes.Product>(TestTypes.Product.class).proxy(),
                        builder.proxy()));
        assertEquals(List.of(true, false), distinctRequests);

        distinctRequests.clear();
        assertSame(filter, subqueries.compile("reviewRating==5", null, ignoreCaseSort, definition)
                .specification()
                .toPredicate(root, new RecordingCriteriaQuery<TestTypes.Product>(TestTypes.Product.class).proxy(),
                        builder.proxy()));
        assertEquals(List.of(true), distinctRequests);
    }

    private static RsqlBackendAdapter backend(
            Predicate filter,
            List<Boolean> distinctRequests,
            boolean duplicatesToManyMatches) {
        return new RsqlBackendAdapter() {
            @Override
            public <T> Specification<T> compile(RsqlCompilationRequest<T> request) {
                distinctRequests.add(request.distinct());
                return (root, query, criteriaBuilder) -> filter;
            }

            @Override
            public boolean duplicatesToManyMatches() {
                return duplicatesToManyMatches;
            }
        };
    }

    // A From whose "category" attribute is an association and whose other attributes are not.
    private static <T> T joining(
            Class<T> type,
            String name,
            String attribute,
            JoinType joinType,
            Set<Join<?, ?>> joins,
            List<String> calls) {
        return proxy(type, (proxy, method, args) -> switch (method.getName()) {
            case "get" -> attributePath(name + "." + args[0], "category".equals(args[0]), calls);
            case "getJoins" -> joins;
            case "join" -> {
                calls.add(name + " left join " + args[0]);
                yield joining(Join.class, "joined", (String) args[0], (JoinType) args[1], Set.of(), calls);
            }
            case "getAttribute" -> proxy(SingularAttribute.class, (model, modelMethod, modelArgs) ->
                    "getName".equals(modelMethod.getName()) ? attribute : defaultValue(modelMethod.getReturnType()));
            case "getJoinType" -> joinType;
            default -> defaultValue(method.getReturnType());
        });
    }

    private static Path<?> attributePath(String name, boolean association, List<String> calls) {
        calls.add(name);
        return proxy(Path.class, (proxy, method, args) -> switch (method.getName()) {
            case "get" -> attributePath(name + "." + args[0], false, calls);
            case "getModel" -> proxy(SingularAttribute.class, (model, modelMethod, modelArgs) ->
                    "isAssociation".equals(modelMethod.getName())
                            ? association
                            : defaultValue(modelMethod.getReturnType()));
            default -> defaultValue(method.getReturnType());
        });
    }

    private static SearchDefinition<TestTypes.Product> definition() {
        return SearchDefinition.builder().entity(TestTypes.Product.class)
                .fields(fields -> {
                    fields.add("email", String.class)
                            .sortable(sorting -> sorting.allowIgnoreCase().allowNullHandling(Sort.NullHandling.NULLS_FIRST));
                    fields.add("expiresAt", java.time.Instant.class)
                            .subtype(TestTypes.PerishableProduct.class)
                            .sortable(sorting -> sorting.allowNullHandling(Sort.NullHandling.NULLS_LAST));
                })
                .build();
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler);
    }

    @SuppressWarnings("unchecked")
    private static Root<TestTypes.Product> namedRoot(String name, RecordingCriteriaBuilder builder) {
        return proxy(Root.class, pathHandler(name, builder));
    }

    @SuppressWarnings("unchecked")
    private static InvocationHandler pathHandler(String name, RecordingCriteriaBuilder builder) {
        return (proxy, method, args) -> switch (method.getName()) {
            case "get" -> {
                String child = name + "." + args[0];
                if (builder != null) {
                    builder.pathReads.add(child);
                }
                yield proxy(Path.class, pathHandler(child, builder));
            }
            case "as" -> expression(name);
            case "toString" -> name;
            default -> defaultValue(method.getReturnType());
        };
    }

    @SuppressWarnings("unchecked")
    private static Expression<?> expression(String name) {
        return proxy(Expression.class, (proxy, method, args) -> switch (method.getName()) {
            case "as" -> expression(name);
            case "toString" -> name;
            default -> defaultValue(method.getReturnType());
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

    private static final class RecordingCriteriaQuery<T> {
        private final Class<?> resultType;
        private final List<Order> orders = new ArrayList<>();

        private RecordingCriteriaQuery(Class<?> resultType) {
            this.resultType = resultType;
        }

        @SuppressWarnings("unchecked")
        private CriteriaQuery<T> proxy() {
            return SearchSpecificationSortingTest.proxy(CriteriaQuery.class, (proxy, method, args) -> {
                if ("getResultType".equals(method.getName())) {
                    return resultType;
                }
                if ("subquery".equals(method.getName())) {
                    return SearchSpecificationSortingTest.proxy(Subquery.class, (subquery, subMethod, subArgs) ->
                            switch (subMethod.getName()) {
                                case "from" -> namedRoot("candidate", null);
                                case "select", "where" -> subquery;
                                default -> defaultValue(subMethod.getReturnType());
                            });
                }
                if ("orderBy".equals(method.getName())) {
                    orders.clear();
                    if (args[0] instanceof List<?> list) {
                        list.forEach(order -> orders.add((Order) order));
                    }
                    return proxy;
                }
                return defaultValue(method.getReturnType());
            });
        }
    }

    private static final class RecordingCriteriaBuilder {
        private final List<String> pathReads = new ArrayList<>();
        private final List<Class<?>> treatedTypes = new ArrayList<>();
        private final List<String> orderCalls = new ArrayList<>();
        private final Predicate exists = SearchSpecificationSortingTest.proxy(
                Predicate.class,
                (predicate, predicateMethod, predicateArgs) -> defaultValue(predicateMethod.getReturnType()));

        @SuppressWarnings("unchecked")
        private CriteriaBuilder proxy() {
            return SearchSpecificationSortingTest.proxy(CriteriaBuilder.class, (proxy, method, args) -> switch (method.getName()) {
                case "treat" -> {
                    treatedTypes.add((Class<?>) args[1]);
                    yield SearchSpecificationSortingTest.proxy(Root.class, pathHandler("treated", this));
                }
                case "lower" -> expression("lower(" + args[0] + ")");
                case "isNull" -> SearchSpecificationSortingTest.proxy(
                        Predicate.class,
                        (predicate, predicateMethod, predicateArgs) -> defaultValue(predicateMethod.getReturnType()));
                case "exists" -> exists;
                case "selectCase" -> selectCase();
                case "asc", "desc" -> {
                    orderCalls.add(method.getName());
                    yield SearchSpecificationSortingTest.proxy(
                            Order.class,
                            (order, orderMethod, orderArgs) -> defaultValue(orderMethod.getReturnType()));
                }
                default -> defaultValue(method.getReturnType());
            });
        }

        @SuppressWarnings("unchecked")
        private CriteriaBuilder.Case<Integer> selectCase() {
            return SearchSpecificationSortingTest.proxy(
                    CriteriaBuilder.Case.class,
                    (proxy, method, args) -> switch (method.getName()) {
                        case "when" -> proxy;
                        case "otherwise" -> expression("case");
                        default -> defaultValue(method.getReturnType());
                    });
        }
    }
}
