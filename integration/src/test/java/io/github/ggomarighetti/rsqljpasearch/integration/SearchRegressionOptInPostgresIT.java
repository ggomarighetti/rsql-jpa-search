package io.github.ggomarighetti.rsqljpasearch.integration;

import io.github.ggomarighetti.rsqljpasearch.compile.CompiledSearch;
import io.github.ggomarighetti.rsqljpasearch.compile.SearchCompiler;
import io.github.ggomarighetti.rsqljpasearch.integration.postgres.PostgresTestEnvironment;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Ticket;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.TicketRepository;
import io.github.ggomarighetti.rsqljpasearch.protection.SearchProtectionException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.BILLING_URGENT_VIP;
import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.NO_TEAM_NO_TAGS;
import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.SUPPORT_URGENT;
import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.SUPPORT_VIP;
import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.byTitle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Searches with the opt-in LIKE and to-many semantics of the Perplexhub backend. */
@DataJpaTest(
        showSql = false,
        properties = {
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "rsql.jpa.search.rsql.perplexhub.explicit-like-wildcards=true",
                "rsql.jpa.search.rsql.perplexhub.to-many-subqueries=true"
        })
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = SearchRegressionTestApplication.class)
class SearchRegressionOptInPostgresIT {
    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        PostgresTestEnvironment.register(registry);
    }

    @Autowired
    private TicketRepository tickets;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private SearchCompiler compiler;

    @BeforeEach
    void seedTickets() {
        SearchRegressionFixtures.seedTickets(entityManager);
    }

    @Test
    void toManyComparisonsMatchElementsIndependently() {
        assertThat(titles("tag==urgent;tag==vip", byTitle())).containsExactly(BILLING_URGENT_VIP);
        assertThat(titles("tag==urgent,tag==vip", byTitle()))
                .containsExactly(SUPPORT_VIP, BILLING_URGENT_VIP, SUPPORT_URGENT);
    }

    @Test
    void negatedToManyComparisonMeansNoElementMatches() {
        assertThat(titles("tag!=urgent", byTitle())).containsExactly(SUPPORT_VIP, NO_TEAM_NO_TAGS);
    }

    @Test
    void toManyFilterNeedsNoDistinctToPageCountAndSortByRelation() {
        Page<Ticket> page = page("tag=in=(urgent,vip)", Sort.by("team"));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent())
                .extracting(Ticket::getTitle)
                .containsExactlyInAnyOrder(BILLING_URGENT_VIP, SUPPORT_URGENT, SUPPORT_VIP)
                .startsWith(BILLING_URGENT_VIP);
        assertThat(titles("status==OPEN,tag==urgent", byTitle()))
                .containsExactly(SUPPORT_VIP, NO_TEAM_NO_TAGS, BILLING_URGENT_VIP, SUPPORT_URGENT);
    }

    @Test
    void likeMatchesTheArgumentAsWritten() {
        assertThat(titles("title=like=printer", byTitle())).isEmpty();
        assertThat(titles("title=like=abc*", byTitle())).containsExactly(NO_TEAM_NO_TAGS);
        assertThat(titles("title=like=abc%", byTitle())).containsExactly(NO_TEAM_NO_TAGS);
        assertThat(titles("title=ilike=ABC*", byTitle())).containsExactly(NO_TEAM_NO_TAGS);
        assertThat(titles("title=notlike=abc*", byTitle()))
                .containsExactly(SUPPORT_VIP, BILLING_URGENT_VIP, SUPPORT_URGENT);
    }

    @Test
    void likeTreatsUnderscoreAndEscapedWildcardsAsText() {
        assertThat(titles("title=like=a_c*", byTitle())).isEmpty();
        assertThat(titles("title=like=100\\%*", byTitle())).containsExactly(SUPPORT_VIP);
        assertThat(titles("title=like=abc\\%*", byTitle())).isEmpty();
    }

    @Test
    void textPatternLimitsDescribeTheExecutedPattern() {
        Sort sort = byTitle();

        assertThatThrownBy(() -> titles("title=like=*printer*", sort))
                .isInstanceOf(SearchProtectionException.class);
    }

    private List<String> titles(String filter, Sort sort) {
        return page(filter, sort).getContent().stream().map(Ticket::getTitle).toList();
    }

    private Page<Ticket> page(String filter, Sort sort) {
        CompiledSearch<Ticket> compiled = compiler.compile(
                filter, null, PageRequest.of(0, 10, sort), SearchRegressionFixtures.tickets());
        return tickets.findAll(compiled.specification(), compiled.pageable());
    }
}
