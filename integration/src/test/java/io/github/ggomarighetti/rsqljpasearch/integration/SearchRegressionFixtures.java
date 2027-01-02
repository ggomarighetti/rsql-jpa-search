package io.github.ggomarighetti.rsqljpasearch.integration;

import io.github.ggomarighetti.rsqljpasearch.definition.SearchDefinition;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Tag;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Team;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Ticket;
import io.github.ggomarighetti.rsqljpasearch.sort.SearchSorting;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Sort;

import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.EQUAL;
import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.IGNORE_CASE;
import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.IGNORE_CASE_LIKE;
import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.IN;
import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.IS_NULL;
import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.LIKE;
import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.NOT_EQUAL;
import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.NOT_LIKE;
import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.NOT_NULL;

final class SearchRegressionFixtures {
    static final String NO_TEAM_NO_TAGS = "abc printer broken";
    static final String SUPPORT_URGENT = "xyz invoice wrong";
    static final String BILLING_URGENT_VIP = "axc both tags";
    static final String SUPPORT_VIP = "100% literal * star";

    private SearchRegressionFixtures() {
    }

    static void seedTickets(TestEntityManager entityManager) {
        Team support = entityManager.persist(new Team("support"));
        Team billing = entityManager.persist(new Team("billing"));
        Tag urgent = entityManager.persist(new Tag("urgent"));
        Tag vip = entityManager.persist(new Tag("vip"));
        entityManager.persist(new Ticket(NO_TEAM_NO_TAGS, "OPEN", null, null));
        entityManager.persist(new Ticket(SUPPORT_URGENT, "CLOSED", support, "note", urgent));
        entityManager.persist(new Ticket(BILLING_URGENT_VIP, "CLOSED", billing, "note", urgent, vip));
        entityManager.persist(new Ticket(SUPPORT_VIP, "OPEN", support, "note", vip));
        entityManager.flush();
        entityManager.clear();
    }

    static SearchDefinition<Ticket> tickets() {
        return SearchDefinition.builder().entity(Ticket.class)
                .limits(limits -> limits.sorting(sorting -> sorting.allowIgnoreCase(true)))
                .fields(fields -> {
                    fields.add("title", String.class)
                            .filterable(filter -> filter.allow(EQUAL, LIKE, NOT_LIKE, IGNORE_CASE_LIKE, IGNORE_CASE))
                            .sortable(SearchSorting.Builder::allowIgnoreCase);
                    fields.add("status", String.class).filterable(filter -> filter.allow(EQUAL, NOT_EQUAL, IN));
                    fields.add("note", String.class).filterable(filter -> filter.allow(EQUAL, IS_NULL, NOT_NULL));
                    fields.add("team", String.class).path("team.name")
                            .filterable(filter -> filter.allow(EQUAL, NOT_EQUAL, IN, IS_NULL, NOT_NULL))
                            .sortable();
                    fields.add("tag", String.class).path("tags.name")
                            .filterable(filter -> filter.allow(EQUAL, NOT_EQUAL, IN));
                })
                .paging()
                .build();
    }

    static Sort byTitle() {
        return Sort.by("title");
    }
}
