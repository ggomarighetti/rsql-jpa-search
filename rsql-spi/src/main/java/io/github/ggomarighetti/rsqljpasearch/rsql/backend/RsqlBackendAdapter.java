package io.github.ggomarighetti.rsqljpasearch.rsql.backend;

import io.github.ggomarighetti.rsqljpasearch.rsql.RsqlCompilationRequest;
import org.springframework.data.jpa.domain.Specification;

/** SPI that translates a validated RSQL request into a JPA specification. */
public interface RsqlBackendAdapter {
    /**
     * Compiles a request that has already passed parser, policy, and field validation.
     *
     * @param request validated compilation request
     * @param <T> entity type
     * @return deferred JPA specification
     */
    <T> Specification<T> compile(RsqlCompilationRequest<T> request);

    /**
     * Validates that this backend can execute every operator used by a definition.
     *
     * @param context minimal backend validation state
     */
    default void validate(RsqlBackendValidationContext context) {
    }

    /**
     * Reports whether {@code ==} and {@code !=} run string arguments containing
     * {@code *} or {@code ^} as patterns, so the text pattern limits apply to them.
     *
     * @return {@code true} when equality is not literal
     */
    default boolean wildcardEquality() {
        return false;
    }

    /**
     * Reports whether a to-many filter can match the same entity more than once,
     * which requires {@code DISTINCT} or an {@code EXISTS} wrapper around the filter.
     *
     * @return {@code true} when the compiled predicate joins collections directly
     */
    default boolean duplicatesToManyMatches() {
        return true;
    }
}
