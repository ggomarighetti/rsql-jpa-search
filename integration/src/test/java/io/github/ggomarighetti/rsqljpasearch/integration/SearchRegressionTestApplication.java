package io.github.ggomarighetti.rsqljpasearch.integration;

import io.github.ggomarighetti.rsqljpasearch.integration.regression.Ticket;
import io.github.ggomarighetti.rsqljpasearch.integration.regression.TicketRepository;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootConfiguration
@EnableAutoConfiguration
@EnableJpaRepositories(basePackageClasses = TicketRepository.class)
@EntityScan(basePackageClasses = Ticket.class)
@Import(RsqlJpaSearchTestAutoConfigurationImportSelector.class)
class SearchRegressionTestApplication {
}
