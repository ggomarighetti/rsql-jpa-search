package io.github.ggomarighetti.rsqljpasearch.rsql.backend.perplexhub;

import java.util.function.Consumer;
import java.util.Objects;

/** Immutable options for the built-in Perplexhub JPA backend. */
public final class PerplexhubRsqlBackendOptions {
    private final boolean strictEquality;
    private final Character likeEscapeCharacter;
    private final boolean explicitLikeWildcards;
    private final boolean toManySubqueries;

    private PerplexhubRsqlBackendOptions(Builder builder) {
        this.strictEquality = builder.strictEquality;
        this.likeEscapeCharacter = builder.likeEscapeCharacter;
        this.explicitLikeWildcards = builder.explicitLikeWildcards;
        this.toManySubqueries = builder.toManySubqueries;
    }

    /**
     * Returns default backend options.
     *
     * @return strict, literal-equality default options
     */
    public static PerplexhubRsqlBackendOptions defaults() {
        return new Builder().build();
    }

    /**
     * Creates an options builder.
     *
     * @return new options builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Reports the configured equality semantics.
     *
     * @return whether string equality remains literal rather than wildcard-based
     */
    public boolean strictEquality() {
        return strictEquality;
    }

    /**
     * Returns the optional LIKE escape character.
     *
     * @return configured LIKE escape character, or {@code null}
     */
    public Character likeEscapeCharacter() {
        return likeEscapeCharacter;
    }

    /**
     * Reports how LIKE operators read their argument.
     *
     * @return {@code true} when only {@code *} and {@code %} in the argument are wildcards;
     *         {@code false} for the legacy behavior that always searches for a substring
     */
    public boolean explicitLikeWildcards() {
        return explicitLikeWildcards;
    }

    /**
     * Reports how comparisons on to-many paths are compiled.
     *
     * @return {@code true} when each comparison becomes its own {@code EXISTS} subquery;
     *         {@code false} for the legacy shared join with {@code DISTINCT}
     */
    public boolean toManySubqueries() {
        return toManySubqueries;
    }

    /** Builder for immutable Perplexhub backend options. */
    public static final class Builder {
        private boolean strictEquality = true;
        private Character likeEscapeCharacter;
        private boolean explicitLikeWildcards;
        private boolean toManySubqueries;

        private Builder() {
        }

        /**
         * Configures literal string equality.
         *
         * @param strictEquality {@code true} for literal equality
         * @return this builder
         */
        public Builder strictEquality(boolean strictEquality) {
            this.strictEquality = strictEquality;
            return this;
        }

        /**
         * Configures the optional LIKE escape character.
         *
         * @param likeEscapeCharacter escape character, or {@code null}
         * @return this builder
         */
        public Builder likeEscapeCharacter(Character likeEscapeCharacter) {
            this.likeEscapeCharacter = likeEscapeCharacter;
            return this;
        }

        /**
         * Makes LIKE operators match the argument as written: {@code *} and {@code %}
         * are the only wildcards, {@code _} is literal and {@code \} escapes the next
         * character. Without it every LIKE argument is wrapped in {@code %...%}.
         *
         * @param explicitLikeWildcards {@code true} to stop the implicit substring search
         * @return this builder
         */
        public Builder explicitLikeWildcards(boolean explicitLikeWildcards) {
            this.explicitLikeWildcards = explicitLikeWildcards;
            return this;
        }

        /**
         * Compiles each comparison on a to-many path to its own {@code EXISTS} subquery,
         * so {@code tag==a;tag==b} matches entities that have both elements and a negated
         * operator means that no element matches. Without it all comparisons share one
         * joined row and the query uses {@code DISTINCT}.
         *
         * @param toManySubqueries {@code true} to match collection elements independently
         * @return this builder
         */
        public Builder toManySubqueries(boolean toManySubqueries) {
            this.toManySubqueries = toManySubqueries;
            return this;
        }

        /**
         * Applies a reusable builder customizer.
         *
         * @param customizer options customizer
         * @return this builder
         */
        public Builder customize(Consumer<Builder> customizer) {
            Objects.requireNonNull(customizer, "customizer must not be null").accept(this);
            return this;
        }

        /**
         * Builds immutable options.
         *
         * @return immutable backend options
         */
        public PerplexhubRsqlBackendOptions build() {
            return new PerplexhubRsqlBackendOptions(this);
        }
    }
}
