package io.github.ggomarighetti.rsqljpasearch.integration;

import io.github.ggomarighetti.rsqljpasearch.compile.CompiledSearch;
import io.github.ggomarighetti.rsqljpasearch.compile.SearchCompiler;
import io.github.ggomarighetti.rsqljpasearch.definition.SearchDefinition;
import io.github.ggomarighetti.rsqljpasearch.integration.postgres.PostgresTestEnvironment;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Contractor;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Employee;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Staff;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.StaffRepository;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Team;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.Ticket;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.TicketRepository;
import io.github.ggomarighetti.rsqljpasearch.policy.SearchPolicy;
import io.github.ggomarighetti.rsqljpasearch.rsql.backend.perplexhub.PerplexhubRsqlEngines;
import io.github.ggomarighetti.rsqljpasearch.rsql.validation.RsqlFilterValidationException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static io.github.ggomarighetti.rsqljpasearch.rsql.operator.RsqlOperators.EQUAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.BILLING_URGENT_VIP;
import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.NO_TEAM_NO_TAGS;
import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.SUPPORT_URGENT;
import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.SUPPORT_VIP;
import static io.github.ggomarighetti.rsqljpasearch.integration.SearchRegressionFixtures.byTitle;

/** Searches over optional relations and collections with the default backend options. */
@DataJpaTest(
        showSql = false,
        properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = SearchRegressionTestApplication.class)
class SearchRegressionPostgresIT {
    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        PostgresTestEnvironment.register(registry);
    }

    @Autowired
    private TicketRepository tickets;

    @Autowired
    private StaffRepository staff;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private SearchCompiler compiler;

    @BeforeEach
    void seedTickets() {
        SearchRegressionFixtures.seedTickets(entityManager);
    }

    @Test
    void orBranchOnOptionalRelationKeepsRowsWithoutIt() {
        assertThat(titles("status==OPEN,team==support", byTitle()))
                .containsExactly(SUPPORT_VIP, NO_TEAM_NO_TAGS, SUPPORT_URGENT);
        assertThat(titles("status==OPEN,tag==urgent", byTitle()))
                .containsExactly(SUPPORT_VIP, NO_TEAM_NO_TAGS, BILLING_URGENT_VIP, SUPPORT_URGENT);
    }

    @Test
    void nullChecksOnOptionalRelationFindRowsWithoutIt() {
        assertThat(titles("team=isnull=true", byTitle())).containsExactly(NO_TEAM_NO_TAGS);
        assertThat(titles("team=notnull=true", byTitle()))
                .containsExactly(SUPPORT_VIP, BILLING_URGENT_VIP, SUPPORT_URGENT);
    }

    @Test
    void falseArgumentInvertsNullChecks() {
        assertThat(titles("note=isnull=false", byTitle()))
                .containsExactly(SUPPORT_VIP, BILLING_URGENT_VIP, SUPPORT_URGENT);
        assertThat(titles("note=notnull=false", byTitle())).containsExactly(NO_TEAM_NO_TAGS);
        assertThat(titles("note=isnull=true", byTitle())).containsExactly(NO_TEAM_NO_TAGS);
        assertThat(titles("note=isnull=", byTitle())).containsExactly(NO_TEAM_NO_TAGS);
        assertThat(titles("team=isnull=false", byTitle()))
                .containsExactly(SUPPORT_VIP, BILLING_URGENT_VIP, SUPPORT_URGENT);
    }

    @Test
    void toManyFilterSortsByRelationAndIgnoringCase() {
        assertThat(titles("tag==urgent", Sort.by("team")))
                .containsExactly(BILLING_URGENT_VIP, SUPPORT_URGENT);
        assertThat(titles("tag==urgent", Sort.by(Sort.Order.desc("title").ignoreCase())))
                .containsExactly(SUPPORT_URGENT, BILLING_URGENT_VIP);
        assertThat(page("tag=in=(urgent,vip)", Sort.by("team")).getTotalElements()).isEqualTo(3);
    }

    @Test
    void toManyFilterWithPlainSortKeepsOneRowPerEntity() {
        assertThat(titles("tag=in=(urgent,vip)", byTitle()))
                .containsExactly(SUPPORT_VIP, BILLING_URGENT_VIP, SUPPORT_URGENT);
    }

    @Test
    void likeKeepsLegacySubstringSemantics() {
        assertThat(titles("title=like=printer", byTitle())).containsExactly(NO_TEAM_NO_TAGS);
        assertThat(titles("title=like=a_c", byTitle())).containsExactly(NO_TEAM_NO_TAGS, BILLING_URGENT_VIP);
    }

    @Test
    void ignoreCaseEqualityAcceptsWildcardCharactersAsText() {
        assertThat(titles("title=icase='100% LITERAL * STAR'", byTitle())).containsExactly(SUPPORT_VIP);
    }

    @Test
    void toManyComparisonsShareOneElementByDefault() {
        assertThat(titles("tag==urgent;tag==vip", byTitle())).isEmpty();
        assertThat(titles("tag!=urgent", byTitle())).containsExactly(SUPPORT_VIP, BILLING_URGENT_VIP);
    }

    @Test
    void selectorNamedLikeThePathOfAnotherFieldFiltersItsOwnPath() {
        SearchDefinition<Ticket> definition = SearchDefinition.builder().entity(Ticket.class)
                .fields(fields -> {
                    fields.add("state", String.class).path("status").filterable(filter -> filter.allow(EQUAL));
                    fields.add("status", String.class).path("title").filterable(filter -> filter.allow(EQUAL));
                })
                .paging()
                .build();
        entityManager.persist(new Ticket("OPEN", "ARCHIVED", null, null));
        entityManager.flush();

        CompiledSearch<Ticket> byState = compiler.compile("state==ARCHIVED", null, PageRequest.of(0, 10), definition);
        CompiledSearch<Ticket> byStatus = compiler.compile("status==OPEN", null, PageRequest.of(0, 10), definition);

        assertThat(tickets.findAll(byState.specification(), byState.pageable()))
                .extracting(Ticket::getTitle)
                .containsExactly("OPEN");
        assertThat(tickets.findAll(byStatus.specification(), byStatus.pageable()))
                .extracting(Ticket::getTitle)
                .containsExactly("OPEN");
    }

    @Test
    void valueTheBackendCannotConvertStaysAFilterValidationError() {
        AtomicBoolean unknown = new AtomicBoolean();
        DefaultFormattingConversionService conversion = new DefaultFormattingConversionService();
        // A converter whose answer changes between validation and execution, like a lookup.
        conversion.addConverter(String.class, Long.class, source -> {
            if (unknown.get()) {
                throw new IllegalStateException("unknown ticket " + source);
            }
            return Long.valueOf(source);
        });
        SearchCompiler lookups = new SearchCompiler(
                PerplexhubRsqlEngines.builder().conversionService(conversion).build(), SearchPolicy.defaults());
        SearchDefinition<Ticket> definition = SearchDefinition.builder().entity(Ticket.class)
                .fields(fields -> fields.add("number", Long.class).path("id")
                        .filterable(filter -> filter.allow(EQUAL)))
                .paging()
                .build();
        CompiledSearch<Ticket> compiled = lookups.compile("number==1", null, PageRequest.of(0, 10), definition);
        Specification<Ticket> specification = compiled.specification();
        Pageable pageable = compiled.pageable();
        unknown.set(true);

        assertThatThrownBy(() -> tickets.findAll(specification, pageable))
                .isInstanceOf(RsqlFilterValidationException.class);
    }

    @Test
    void subtypeSortWithOptionalRelationKeepsRowsWithoutIt() {
        Team support = entityManager.persist(new Team("staff-support"));
        entityManager.persist(new Employee("ana", support, 3));
        entityManager.persist(new Employee("bruno", null, 1));
        entityManager.persist(new Contractor("carla", support));
        entityManager.persist(new Contractor("dario", null));
        entityManager.flush();
        entityManager.clear();
        SearchDefinition<Staff> definition = SearchDefinition.builder().entity(Staff.class)
                .limits(limits -> limits.sorting(sorting -> sorting.maxRelationOrders(2)))
                .fields(fields -> {
                    fields.add("name", String.class).filterable().sortable();
                    fields.add("level", Integer.class).subtype(Employee.class).filterable().sortable();
                    fields.add("team", String.class).path("team.name").filterable().sortable();
                })
                .paging()
                .build();

        CompiledSearch<Staff> compiled = compiler.compile(
                null, null, PageRequest.of(0, 10, Sort.by("level", "team", "name")), definition);

        assertThat(staff.findAll(compiled.specification(), compiled.pageable()))
                .extracting(Staff::getName)
                .containsExactly("bruno", "ana", "carla", "dario");
    }

    private List<String> titles(String filter, Sort sort) {
        return page(filter, sort).getContent().stream().map(Ticket::getTitle).toList();
    }

    private Page<Ticket> page(String filter, Sort sort) {
        Pageable pageable = PageRequest.of(0, 10, sort);
        CompiledSearch<Ticket> compiled =
                compiler.compile(filter, null, pageable, SearchRegressionFixtures.tickets());
        return tickets.findAll(compiled.specification(), compiled.pageable());
    }
}
