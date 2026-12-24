# AGENT Instructions

# Fintrack - Engineering Instructions

## 1. Project Overview

Fintrack is a personal finance application focused on:
- Expense tracking
- Savings tracking
- Gmail-based transaction extraction
- Financial transaction management

The application integrates with Gmail API to retrieve relevant financial emails and extract transaction information.

## 2. Engineering Principles

- Prioritize correctness, security, maintainability, and simplicity.
- Simplicity is preferred over cleverness.
- Dont introduce unnecessary complexity or abstractions.
- Understand the existing codebase before implementing changes.
- Follow existing architectural and coding conventions.
- Avoid unnecessary abstractions and overengineering.
- Prefer incremental and testable changes.
- Do not introduce dependencies without justification.
- Do not modify unrelated files.

## 3. Repository Exploration

Before implementing any feature:

1. Inspect the project structure.
2. Read build.gradle.kts and application configuration.
3. Identify Java and Spring Boot versions.
4. Understand existing packages and architectural patterns.
5. Inspect related classes, services, controllers, and repositories.
6. Identify existing tests.
7. Explain the proposed implementation before complex changes.

Never assume a class, endpoint, database schema, or dependency exists without checking.

## 4. Backend Standards

- Use Java and Spring Boot conventions already established in the project.
- Follow clear separation of responsibilities.
- Keep controllers focused on HTTP concerns.
- Keep business logic in appropriate service components.
- Use constructor-based dependency injection.
- Apply request validation.
- Handle exceptions consistently.
- Avoid exposing internal implementation details through API responses.
- Use DTOs for API contracts where appropriate.
- Avoid unnecessary changes to existing API contracts.

## 5. Gmail Integration Standards

- Use the minimum required Gmail OAuth scopes.
- The application must use read-only Gmail access unless explicitly approved otherwise.
- Never send, delete, archive, or modify Gmail messages.
- Never hardcode OAuth credentials, client secrets, or access tokens.
- Never expose tokens or sensitive email content in logs.
- Handle expired access tokens and API errors safely.
- Handle missing headers, malformed messages, and multipart MIME content.
- Treat email content as untrusted external input.
- Do not assume every financial email represents a completed transaction.
- Avoid duplicate transaction imports.

## 6. Financial Data Integrity

- Use appropriate numeric types for monetary values.
- Never use floating-point arithmetic for financial calculations.
- Preserve transaction currency.
- Handle transaction dates and time zones explicitly.
- Validate extracted amounts and transaction references.
- Do not silently discard uncertain parsing results.
- Keep raw email data separate from normalized transaction records when appropriate.
- Make transaction imports idempotent.

## 7. Database Standards

- Inspect the existing database and entity relationships before changing schemas.
- Use the project's existing persistence approach.
- Avoid destructive schema changes.
- Use migrations if the project has a migration system.
- Preserve data integrity and define appropriate constraints.
- Avoid N+1 query problems.

## 8. Testing Standards

- Add unit tests for business logic.
- Add integration tests for API and persistence behavior where appropriate.
- Test Gmail parsing independently from live Gmail API calls.
- Mock external API dependencies in automated tests.
- Include edge cases and failure scenarios.
- Never remove or weaken tests just to make a build pass.

## 9. Security

- Follow least-privilege access.
- Keep secrets outside source control.
- Validate all external inputs.
- Do not log credentials, OAuth tokens, or sensitive financial information.
- Do not expose personal financial data unnecessarily.
- Review authorization before adding sensitive endpoints.

## 10. Development Workflow

For every task:

1. Understand the requirement.
2. Explore the relevant code.
3. Create an implementation plan for non-trivial tasks.
4. Implement the smallest appropriate change.
5. Run relevant tests.
6. Inspect the final Git diff.
7. Report modified files, test results, and remaining concerns.

If tests cannot run, explain why.

Never claim that an implementation is verified when it has not been tested.

## 11. Approval Boundaries

Do not perform these actions without explicit approval:

- Destructive database operations.
- Removing important project files.
- Changing Gmail OAuth permissions.
- Adding sensitive external integrations.
- Pushing changes to remote repositories.
- Deploying to production.
