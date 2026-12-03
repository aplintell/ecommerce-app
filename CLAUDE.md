# CLAUDE.md

Notes for anyone (human or agent) working in this repo. Read this first.

## What this project is

A server-rendered ecommerce web app. Guests browse a product catalog, keep a cart in the session and pay by card through a fake payment gateway. It is one Spring Boot MVC application with Thymeleaf views.

Stack: Java 21, Spring Boot 4.1, Spring MVC, Thymeleaf, Spring Data JPA (Hibernate 7), Bean Validation, Spring Security (CSRF and headers for now), Flyway. H2 runs in the default profile and in tests; MySQL 8 runs in the `prod` profile. The README has the full run instructions.

## Commands

Always use the Maven wrapper. There is no global Maven install.

```bash
./mvnw spring-boot:run                  # run the app on http://localhost:8080
./mvnw clean verify                     # full build with all tests
./mvnw test -Dtest=CartServiceTest      # run one test class
```

The wrapper needs JDK 21. If the build complains about the Java version, check `JAVA_HOME`.

## Code layout

Code is grouped by feature, not by layer:

```
src/main/java/com/example/ecommerce/
  catalog/    products, categories, search
  cart/       session cart
  checkout/   checkout form and flow
  order/      orders and order confirmation
  payment/    PaymentGateway and the fake gateway
  config/     Spring config (security, clock, formatting)
  web/        global exception handling
```

- Tests mirror the same packages under `src/test/java/`.
- Templates live in `src/main/resources/templates/<feature>/`.
- Database changes go in a new Flyway migration in `src/main/resources/db/migration/`, named `V{next number}__short_description.sql`. Never edit a migration that already exists. Hibernate runs with `ddl-auto=validate`, so the entities and the schema have to match.

## Conventions

- New feature work starts with a PRP in `PRPs/`. Use `PRPs/ecommerce-web-app.md` as the format to follow.
- Prices and totals are always computed on the server.
- Don't log secrets or personal data: no passwords, tokens, card numbers or CVVs.
- Keep CSRF protection on for every form and POST endpoint.
- Follow the patterns already in the codebase before adding new ones. If you think a new pattern is needed, say why.

## Testing

Unit tests alone don't prove a feature works. A feature counts as tested when it has:

- **Integration tests** that start the Spring context (`@SpringBootTest` with MockMvc) and use a real database. External infrastructure such as Kafka runs in Testcontainers, not in mocks. A good integration test follows one request all the way through: controller, service, database, and the Kafka message if there is one.
- **System tests** for the main user flows. These run the whole stack with `docker compose` (the app, Kafka, and Mailpit to catch outgoing email) and drive it over real HTTP, the way a user would. For example: log in, read the confirmation email from Mailpit, open the link, check the session, log out.
- Unit tests for pure logic are welcome, but they don't count on their own.

Each PRP spells out the exact commands for its integration and system tests.

## Definition of done

A feature is done when all four of these are true. When they are, stop and report. Don't add extra improvements; list them as follow-ups.

1. Every acceptance criterion in the PRP has an integration or system test, and it passes.
2. `./mvnw clean verify` and the system tests pass, including all the old tests.
3. The reviewer has approved, with nothing left marked as blocker or should fix.
4. The diff only contains changes the PRP asked for.

## Language

- **Chat is in Vietnamese.** Everything a person reads in the terminal or in tmux is written in Vietnamese: answers to the user, messages between agents (`SendMessage`), progress updates and reports. Keep technical terms, file names, commands and error logs as they are.
- **Files are in English.** Everything saved to the repo is written in English: code, comments, docs, PRPs, test names, commit messages and PR descriptions.

## Writing style for docs

Write for people, the way an engineer writes for a teammate.

- Short sentences. Say the point first. Use a concrete example when it helps.
- Use plain words. Avoid filler like "robust", "seamless", "leverage" or "comprehensive", and openers like "This document serves to...".
- Use bold and capital letters sparingly. If everything is bold, nothing stands out.
- Keep lists flat. One level of bullets is usually enough.
- No emoji in docs.
