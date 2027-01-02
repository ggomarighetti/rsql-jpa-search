# Changelog

All notable changes to this project are documented here. Releases follow
Semantic Versioning and release notes are maintained from Conventional Commits.

## [2.0.2](https://github.com/ggomarighetti/rsql-jpa-search/compare/v2.0.1...v2.0.2) (2027-01-02)

This patch release corrects compiled searches that returned the wrong rows,
failed in the database, or reported server-side failures as request
validation errors. Two further corrections change the results of filters that
work today, so they ship as backend options that stay off by default
([#129](https://github.com/ggomarighetti/rsql-jpa-search/pull/129)).

### Bug Fixes

- Join the relations used by filters with `LEFT JOIN`. An `OR` branch or a
  null check on an optional relation no longer drops entities without it, so
  `status==OPEN,team==support` keeps open entities that have no team and
  `team=isnull=true` finds them.
- Sort through optional relations with `LEFT JOIN` when a subtype field forces
  criteria sorting, as Spring Data does for its own sort.
- Move a to-many filter into `EXISTS` when the sort needs a relation, ignores
  case, or sets null handling. `SELECT DISTINCT` cannot order by those
  expressions and the request used to fail in the database. Requests that
  already worked keep the same SQL.
- Honor `false` in `=isnull=` and `=notnull=`. The argument was accepted and
  ignored, so `=isnull=false` ran as `IS NULL`.
- Filter the declared path when a selector is named like the path of another
  field. The filter used to end on the other field's column.
- Stop applying wildcard limits to `=icase=`, which is an equality.
- Apply the `filter.text` limits to `==` and `!=` when strict equality is off,
  where `*` runs as a wildcard and `^` ignores case.
- Report only `IllegalArgumentException` from the backend and from query
  specifications as `RSQL_RULES_FORBIDDEN` or `QUERY_RULES_FORBIDDEN`. Any
  other failure now propagates instead of reaching the client as a validation
  error.

### Features

- Add `rsql.jpa.search.rsql.perplexhub.explicit-like-wildcards`. LIKE
  operators match the argument as written: `*` and `%` are the only
  wildcards, `_` is plain text and `\` escapes. This is the syntax the
  `filter.text` limits describe. By default every argument is still matched
  as a substring.
- Add `rsql.jpa.search.rsql.perplexhub.to-many-subqueries`. Each comparison on
  a to-many path runs in its own `EXISTS`, so `tag==urgent;tag==vip` matches
  entities that have both elements, negated operators mean that no element
  matches, and no `DISTINCT` is needed.
- Both options are also available on `PerplexhubRsqlBackendOptions`, and
  custom backends can describe the same capabilities through two default
  methods on `RsqlBackendAdapter`: `wildcardEquality()` and
  `duplicatesToManyMatches()`.

### Dependencies

- Update the Spring Boot dependency baseline from 4.1.2 to 4.2.1.
- Update test and build tooling, including Maven 3.10.3, Surefire/Failsafe
  3.7.0, Maven Source Plugin 3.5.0, and datasource-proxy 1.11.2.

### Build and CI

- Retry Maven Central downloads longer when the repository answers HTTP 429.
- Refresh verification, security scanning, and release actions.

### Documentation

- Rewrite the README around the updated search tutorial, with diagrams of the
  request flow and the search contract.
- Document operator semantics, the new backend options, and which failures
  are reported as validation errors.

### Compatibility

- Keep the existing modular Maven coordinates and Java 17 minimum.
- The public API only grows. Existing `RsqlBackendAdapter` implementations
  compile and run unchanged.
- Review code that relied on non-validation failures surfacing as
  `RsqlFilterValidationException` or `SearchQueryValidationException`: it now
  receives the original exception. Custom predicates and query specifications
  should throw `IllegalArgumentException` or the validation exception to
  reject a value.
- Filters through optional relations can return more rows than before, because
  entities without the relation are no longer dropped.

## [2.0.1](https://github.com/ggomarighetti/rsql-jpa-search/compare/v2.0.0...v2.0.1) (2026-11-12)

This patch release updates the default backend to PerplexHub RSQL 7.0.3.
Both `io.github.perplexhub:rsql-jpa` and `rsql-common` move together from
7.0.2 to 7.0.3, preserving the existing search API and modular coordinates.
The upstream update fixes managed-type lookup for element collections of
basic types, including enums
([PerplexHub #210](https://github.com/perplexhub/rsql-jpa-specification/pull/210)).

### Dependencies

- Update the Spring Boot dependency baseline from 4.1.0 to 4.1.2 and the
  PerplexHub RSQL integration from 7.0.2 to 7.0.3.
- Delegate the compatible managed dependency set, including JUnit and Logback,
  to the Spring Boot BOM instead of maintaining separate version overrides.
- Update test and build tooling, including Maven 3.10.0, Surefire/Failsafe 3.6.1,
  JaCoCo 0.8.16, ArchUnit 1.5.1, datasource-proxy 1.11.1, and JReleaser 1.27.0.

### Bug Fixes

- Keep the published PerplexHub adapter's existing transitive JPA starter on
  the project-managed Spring Boot baseline. Standalone consumers previously
  resolved PerplexHub's Spring Boot 4.0.3, Logback 1.5.32, and Log4j 2.25.3
  instead of the versions validated inside the multi-module build.
- Align Surefire and Failsafe versions and group their dependency updates after
  the Surefire 3.6.0 incompatibility with Jazzer agent attachment.
- Manage the Maven Dependency Plugin centrally so quality scripts use the
  configured version.

### Build and CI

- Publish the signed SLSA provenance bundle in `.intoto.jsonl` format as well
  as the existing Sigstore JSON format so OpenSSF Scorecard can discover it.
- Verify release artifact checksums and provenance before publication.
- Generate and scan SBOMs for standalone starter and selective-module consumers
  as well as the reactor, catching vulnerable transitive dependency resolution.
- Let Dependabot manage CI tool images and synchronize related CodeQL actions.
- Apply a seven-day cooldown to Maven dependency updates and keep test-plugin
  updates grouped.
- Refresh verification, security scanning, coverage, and release actions.

### Documentation

- Add English and Spanish tutorial links to the README.
- Document the dependency-update policy and local quality verification commands.

### Compatibility

- Keep the existing modular Maven coordinates and Java 17 minimum.
- No library source or public API changes are included in this patch release.

## [2.0.0](https://github.com/ggomarighetti/rsql-jpa-search/compare/v1.0.1...v2.0.0) (2026-06-24)

### Maintainer Note

Thanks for the feedback received after the first release.

Version 2.0.0 is the step where `rsql-jpa-search` stops being source code
extracted from a module inside a REST API project and becomes the library shape
it deserved from the beginning: a multi-module Maven architecture, clearer
package boundaries, CI, compatibility checks, fuzz testing, SBOM/security
metadata, and an initial documentation set.

This release also adds the standard project files expected from an open source
library, including contributing guidelines, changelog, code of conduct,
security/support docs, governance notes, and release documentation.

As part of that work, the library was renamed from `jpa-rsql-search` to
`rsql-jpa-search`. The new name follows the naming style already used by
related RSQL libraries such as `rsql-parser` and `rsql-jpa-specification`.

Because of this rename and the v2 modular architecture, version 2.0.0 is
intentionally breaking compared with 1.0.x. Maven coordinates, Java imports,
Spring Boot properties, and auto-configuration names changed from the 1.0.x
line. Please read the updated Getting Started section and documentation before
upgrading.

### ⚠ BREAKING CHANGES

* Rename the project and repository from `jpa-rsql-search` to
  `rsql-jpa-search`.
* Rename published Maven modules from `jpa-rsql-search-*` to
  `rsql-jpa-search-*`.
* Move the Java namespace from
  `io.github.ggomarighetti.jparsqlsearch` to
  `io.github.ggomarighetti.rsqljpasearch`.
* Rename the Spring Boot property prefix from `jpa.rsql.search` to
  `rsql.jpa.search`.
* Rename Spring Boot auto-configuration types to use the `RsqlJpaSearch`
  prefix.

### refactor

* rename project to rsql-jpa-search ([#39](https://github.com/ggomarighetti/rsql-jpa-search/issues/39)) ([fcea9e8](https://github.com/ggomarighetti/rsql-jpa-search/commit/fcea9e8f63cb81131d22bf1cfc7f96fc3ab3193f))


### Features

* harden search validation and rsql extensibility ([#24](https://github.com/ggomarighetti/rsql-jpa-search/issues/24)) ([e7c236a](https://github.com/ggomarighetti/rsql-jpa-search/commit/e7c236ac22592e7cce145fae6b8e7fb8c9829b22))
* introduce the modular v2 architecture ([#26](https://github.com/ggomarighetti/rsql-jpa-search/issues/26)) ([207bd2e](https://github.com/ggomarighetti/rsql-jpa-search/commit/207bd2e2307aba2b1d70f67169017f4bf888c97e))
* **security:** adopt OpenSSF supply-chain controls ([#27](https://github.com/ggomarighetti/rsql-jpa-search/issues/27)) ([9dc72a6](https://github.com/ggomarighetti/rsql-jpa-search/commit/9dc72a6f52a69893bb7b773e2424cca653a5857d))


### Bug Fixes

* **security:** keep OSV scanning compatible with SHA enforcement ([8093b77](https://github.com/ggomarighetti/rsql-jpa-search/commit/8093b77e44632792f339955e03dc72eb04f3184c))
* **security:** pin ClusterFuzzLite base image ([#29](https://github.com/ggomarighetti/rsql-jpa-search/issues/29)) ([93c22ac](https://github.com/ggomarighetti/rsql-jpa-search/commit/93c22ac6ff439ec5618a542d784498de4637b26e))


### Documentation

* add pull request standards ([#42](https://github.com/ggomarighetti/rsql-jpa-search/issues/42)) ([b74b46a](https://github.com/ggomarighetti/rsql-jpa-search/commit/b74b46acde104c0334aa1a3350fdf6a94dd77f5d))
* organize repository documentation ([#31](https://github.com/ggomarighetti/rsql-jpa-search/issues/31)) ([0eeeff6](https://github.com/ggomarighetti/rsql-jpa-search/commit/0eeeff609925e61309acd02c71ae123ee0c071a3))
* streamline README and split reference docs ([#40](https://github.com/ggomarighetti/rsql-jpa-search/issues/40)) ([c3ac333](https://github.com/ggomarighetti/rsql-jpa-search/commit/c3ac33330196939770e8b6c747f3eb16e593693e))


### Dependencies

* **deps:** bump the maven-dependencies group across 1 directory with 3 updates ([#38](https://github.com/ggomarighetti/rsql-jpa-search/issues/38)) ([d744905](https://github.com/ggomarighetti/rsql-jpa-search/commit/d7449055e6e413c800f471031816bd616c83ff1c))

## [1.0.1](https://github.com/ggomarighetti/rsql-jpa-search/releases/tag/v1.0.1) (2026-06-18)

### Release Metadata

- Correct the published developer name to Guillermo Orue Marighetti.
- Publish release artifacts to GitHub Packages in addition to Maven Central.

## [1.0.0](https://github.com/ggomarighetti/rsql-jpa-search/releases/tag/v1.0.0) (2026-06-17)

### Features

- Define a stable Spring-friendly contract for guarded RSQL to JPA
  `Specification` compilation.
- Provide `SearchDefinition<T>` as the public boundary for exposed selectors,
  entity paths, filtering, sorting, paging, query text, validation rules, and
  protection limits.
- Include bounded RSQL parsing, operator whitelisting, value conversion,
  structured validation errors, and mandatory application-owned predicates.
- Ship Spring Boot auto-configuration and configuration metadata for
  `jpa.rsql.search.*` properties.
- Support Java 17+, Spring Boot 4.x, Spring Data JPA, Hibernate Validator, and
  PostgreSQL-backed integration coverage.

### Release Infrastructure

- Publish `io.github.ggomarighetti:jpa-rsql-search:1.0.0` to Maven Central via
  Central Portal and JReleaser.
- Generate and validate release Javadocs, source artifacts, PGP signatures, and
  Maven Central checksums.
- Manage future release PRs with Release Please and Conventional Commits.
