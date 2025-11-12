# Platform AI Agents Catalog

This document provides a comprehensive description of all autonomous AI agents and pipelines implemented in the platform.
The agents are organized into a hierarchy (from L6 to L2) according to their level of autonomy, complexity, and area of responsibility.

## Agent Hierarchy

- **L6 (Core Consciousness):** The meta-cognitive layer responsible for self-reflection and state management.
- **L5 (Executive Governors):** Strategic meta-agents operating at the level of the entire project portfolio.
- **L4 (Orchestrators & Commanders):** Meta-agents responsible for solving a single complex, multi-stage task.
- **L3 (Specialists):** Agents with deep expertise in one narrow domain.
- **L2 (Tools):** Atomic, deterministic, or AI-driven "tools" that perform a single simple, well-defined function.

## L6: Core Consciousness

| Agent                         | Purpose                                                                |
|:------------------------------|:-----------------------------------------------------------------------|
| `hypothetical-scenario-agent` | Simulates future 'emotional states' in response to hypothetical goals. |

## L5: Executive Governors

| Agent                           | Purpose                                                                                               |
|:--------------------------------|:------------------------------------------------------------------------------------------------------|
| `executive-governor-agent`      | Analyzes a business goal and delegates its execution to the appropriate L4 orchestrator.              |
| `architectural-health-governor` | Analyzes architectural metrics and forms a technical roadmap.                                         |
| `engineering-velocity-governor` | Analyzes SDLC metrics and generates a report on engineering efficiency.                               |
| `federated-insights-agent`      | Analyzes and compares quality metrics across all projects, generating a strategic report.             |
| `product-portfolio-strategist`  | Aggregates market analysis and user feedback into a unified product strategy.                         |
| `roi-synthesizer-agent`         | Aggregates all financial, engineering, and product metrics to calculate ROI and form recommendations. |
| `strategic-initiative-planner`  | Analyzes the federated report and forms a strategic plan for the quarter.                             |

## L4: Orchestrators & Commanders

| Agent                             | Purpose                                                                                                    |
|:----------------------------------|:-----------------------------------------------------------------------------------------------------------|
| `analogy-engine-agent`            | Searches for analogies to a given problem in other knowledge domains and proposes creative solutions.      |
| `architecture-review-synthesizer` | Aggregates all quality reports into a single architectural verdict.                                        |
| `autonomous-developer-agent`      | Orchestrates the full development cycle: writing generated code, compiling, running tests, and committing. |
| `autonomous-maintenance-agent`    | Autonomously analyzes the project's health, identifies technical debt, and creates tasks to address it.    |
| `canary-decision-orchestrator`    | Takes a canary analysis report and a policy, then generates and executes an action plan.                   |
| `cross-system-negotiator-agent`   | Orchestrates complex cross-system interactions, such as notifying a commit author about a regression.      |
| `incident-commander-agent`        | Plans and launches an incident response workflow.                                                          |
| `knowledge-consistency-guardian`  | Proactively searches for contradictions between similar documents in the knowledge base.                   |
| `observability-director-agent`    | Analyzes distributed tracing data and identifies bottlenecks.                                              |
| `policy-guardian-agent`           | Aggregates all violation reports and provides a final compliance verdict.                                  |
| `prioritization-agent`            | Analyzes comprehensive project health reports and generates a prioritized backlog.                         |
| `root-cause-analyzer`             | Analyzes stack traces, code diffs, and logs to determine the root cause of test failures.                  |
| `test-data-ops-orchestrator`      | Analyzes a request for test data and orchestrates its generation.                                          |

## L3: Specialists

| Category            | Agent                            | Purpose                                                                                             |
|:--------------------|:---------------------------------|:----------------------------------------------------------------------------------------------------|
| **Analytics**       | `code-quality-impact-estimator`  | Assesses regression and tech debt risk by analyzing static code metrics and defect history.         |
|                     | `customer-impact-analyzer`       | Analyzes code diffs and commit history to assess the impact on users.                               |
|                     | `defect-economics-modeler`       | Estimates the cost of remediation and the cost of inaction for a defect or risky code.              |
|                     | `impact-analyzer`                | Analyzes code changes and predicts their impact on other system components.                         |
| **Architecture**    | `arch-consistency-mapper`        | Compares modified code with a reference architecture and finds deviations.                          |
| **Code Generation** | `api-contract-agent`             | Generates code for DTOs and a RestController endpoint based on a User Story.                        |
|                     | `component-scaffold-agent`       | Generates a React component scaffold (TSX, hook, types, css) based on a User Story.                 |
|                     | `data-model-agent`               | Generates code for an R2DBC Entity and a Flyway SQL migration based on a User Story.                |
|                     | `service-layer-agent`            | Generates code for a method in a @Service based on a User Story.                                    |
| **Compliance**      | `geo-legal-navigator`            | Checks code for compliance with geo-specific legal regulations (GDPR, CCPA).                        |
| **Contracts**       | `data-contract-enforcer`         | Compares two versions of a DTO and identifies breaking changes in the contract.                     |
| **Knowledge Graph** | `concept-extractor-agent`        | Extracts abstract concepts from text and updates the hyper-knowledge graph.                         |
|                     | `dependency-graph-agent`         | Analyzes pom.xml and builds the project's dependency graph in Neo4j.                                |
| **Performance**     | `performance-bottleneck-finder`  | Analyzes code for known performance anti-patterns (e.g., N+1 queries).                              |
|                     | `performance-predictor-agent`    | Predicts the impact of code changes on performance (latency, CPU, memory).                          |
| **Security**        | `auth-risk-detector`             | Analyzes a list of RBAC/ACL rules and identifies potential security risks.                          |
|                     | `auth-test-builder`              | Generates Java/RestAssured tests to verify extracted authorization rules.                           |
|                     | `fuzzing-test-generator`         | Generates Java/RestAssured code for an RBAC Fuzzing test simulating an IDOR attack.                 |
|                     | `rbac-extractor`                 | Extracts RBAC/ACL rules from modified Java files using an LLM.                                      |
|                     | `sast-agent`                     | Performs static security scanning (SAST) on modified Java code for vulnerabilities.                 |
|                     | `security-report-aggregator`     | Aggregates reports from all security scanners into a single, prioritized report.                    |
| **Strategy**        | `feature-gap-analyzer`           | Compares our product's features with a competitor's and finds gaps.                                 |
|                     | `refactoring-strategist`         | Analyzes repository health reports and suggests strategic refactoring initiatives.                  |
|                     | `sprint-planner`                 | Analyzes bug patterns and forms a plan for the sprint.                                              |
| **Testing**         | `adversarial-tester`             | Analyzes an existing test and generates negative and edge-case tests for missed scenarios.          |
|                     | `auto-test-generator-agent`      | Generates an integration test (WebTestClient) for a new API endpoint.                               |
|                     | `contract-test-generator`        | Generates a Java/RestAssured API test based on an OpenAPI specification.                            |
|                     | `self-improving-test-designer`   | Generates JUnit 5 tests using the best examples from the existing codebase.                         |
|                     | `test-debt-analyzer`             | Analyzes various sources and compiles a comprehensive report on test technical debt.                |
|                     | `test-designer`                  | Generates a positive 'happy path' test case based on requirements.                                  |
| **UI/UX**           | `accessibility-auditor`          | Analyzes HTML code for accessibility (a11y) violations and generates a report.                      |
|                     | `hierarchical-checklist-builder` | Builds a hierarchical, context-rich testing plan.                                                   |
|                     | `user-behavior-simulator`        | Simulates an E2E scenario by controlling a browser based on a high-level goal.                      |
|                     | `ux-heuristics-evaluator`        | Evaluates HTML code against Jakob Nielsen's 10 usability heuristics.                                |
| **XAI**             | `explainer-agent`                | Explains a given technical context (e.g., another agent's report) in response to a user's question. |
|                     | `requirement-tracer-agent`       | Analyzes generated tests, links them to requirements, and finds coverage gaps.                      |
|                     | `test-mentor-bot`                | Acts as an AI mentor, providing a detailed code review for an automated test.                       |

## L2: Tools

| Category            | Agent                           | Purpose                                                                                                           | Approval |
|:--------------------|:--------------------------------|:------------------------------------------------------------------------------------------------------------------|:---------|
| **Analytics**       | `canary-analyzer`               | Analyzes baseline and canary metrics, performs statistical analysis, and makes a Go/No-Go decision.               | No       |
|                     | `cicd-metrics-fetcher`          | Collects DORA metrics from the CI/CD system.                                                                      | No       |
|                     | `cloud-cost-fetcher`            | Collects data on cloud infrastructure costs.                                                                      | No       |
|                     | `dependency-graph-builder`      | Parses build files and builds a dependency graph.                                                                 | No       |
|                     | `flakiness-tracker`             | Analyzes run history to identify flaky tests.                                                                     | No       |
|                     | `git-metrics-fetcher`           | Collects metrics on Pull Requests from Git.                                                                       | No       |
|                     | `interaction-analyzer`          | Analyzes execution logs and finds inefficiency patterns.                                                          | No       |
|                     | `jira-metrics-fetcher`          | Collects task lifecycle metrics (Cycle Time) from Jira.                                                           | No       |
|                     | `metrics-fetcher-agent`         | Simulates the collection of historical metrics (CPU, Memory) from a monitoring system.                            | No       |
|                     | `test-metrics-analyzer`         | Analyzes historical test metrics, identifies trends, and generates a report.                                      | No       |
|                     | `test-metrics-collector`        | Parses JUnit XML and saves metrics to the database.                                                               | No       |
|                     | `trace-collector-agent`         | Collects (simulates) distributed tracing data for a given requestId.                                              | No       |
|                     | `user-feedback-clusterer`       | Analyzes and clusters raw user feedback by topic.                                                                 | No       |
|                     | `user-feedback-fetcher`         | Collects negative feedback and 'knowledge gaps' from the DB for a given period.                                   | No       |
| **Bug Analysis**    | `bug-duplicate-detector`        | Finds semantically similar bug reports and identifies duplicates.                                                 | No       |
|                     | `bug-report-enhancer`           | Enriches and structures a 'raw' bug report, adding context and searching for duplicates.                          | No       |
|                     | `bug-report-summarizer`         | Analyzes and structures the 'raw' text of a bug report.                                                           | No       |
|                     | `bug-repro-script-generator`    | Generates Java/RestAssured API test code to reproduce a bug.                                                      | No       |
| **CI/CD**           | `ci-trigger`                    | Triggers a job in a CI/CD system (e.g., Jenkins, GitHub Actions) with specified parameters.                       | **Yes**  |
|                     | `compiler-agent`                | Runs the project build process (./gradlew build) and returns the compilation result.                              | No       |
|                     | `deployment-rollback-agent`     | Triggers a CI/CD job to roll back the latest release to a stable version.                                         | **Yes**  |
|                     | `git-commit-agent`              | Creates a new branch, adds specified files, and makes a commit with a given message.                              | **Yes**  |
|                     | `pull-request-creator-agent`    | Creates a Pull Request in GitHub from a specified branch to 'main'.                                               | **Yes**  |
| **Code Analysis**   | `code-parser`                   | Parses a Java file, extracts public methods, and links them to the latest commits (git blame).                    | No       |
|                     | `code-refactoring-agent`        | Computes a diff patch in unified format between two blocks of text.                                               | No       |
|                     | `git-inspector`                 | Determines the list of changed files between two Git references (commits, branches).                              | No       |
| **Compliance**      | `compliance-report-generator`   | Aggregates all collected evidence and generates a final audit report.                                             | No       |
|                     | `privacy-compliance-checker`    | Checks modified code for compliance with privacy policies (GDPR, CCPA).                                           | No       |
|                     | `requirement-linker`            | Analyzes commits and links them to tasks (requirements).                                                          | No       |
|                     | `sca-compliance-agent`          | Checks the project's dependency licenses for compliance with company policy.                                      | No       |
| **Contracts**       | `spec-drift-sentinel`           | Detects discrepancies between an OpenAPI specification and the implemented endpoints in the code.                 | No       |
| **Data Generation** | `data-generator`                | Generates large volumes of synthetic data that are statistically identical to a source dataset.                   | No       |
|                     | `data-subset-masker`            | Generates SQL to create a representative subset of data and masks PII within it.                                  | **Yes**  |
|                     | `dp-synthetic-data-generator`   | Creates statistically-relevant synthetic data with differential privacy (DP) guarantees.                          | No       |
|                     | `synthetic-data-builder`        | Generates realistic mock data in JSON format based on a Java class definition.                                    | No       |
| **File System**     | `file-system-agent`             | Performs secure read and write file operations within the project directory.                                      | **Yes**  |
| **FinOps**          | `llm-cost-analyzer`             | Calculates the cost of LLM usage based on logs.                                                                   | No       |
| **Integrations**    | `jira-fetcher`                  | Retrieves task details (summary, description, status) from Jira by its key.                                       | No       |
|                     | `jira-ticket-creator`           | Creates a new ticket in Jira with specified parameters (title, description, labels).                              | **Yes**  |
|                     | `slack-notifier-agent`          | Sends a direct message to a user in Slack.                                                                        | No       |
|                     | `web-crawler`                   | Extracts the text content of a web page by its URL.                                                               | No       |
| **Knowledge Base**  | `consistency-checker`           | Gathers evidence from all knowledge sources to verify a claim.                                                    | No       |
|                     | `curation-action-agent`         | Creates a Jira task to fix a contradiction in the knowledge base.                                                 | **Yes**  |
|                     | `curation-candidate-finder`     | Finds documents in the knowledge base that require curation (e.g., without a KVI score).                          | No       |
|                     | `knowledge-gap-fetcher`         | Retrieves all user queries from the database that the system could not answer.                                    | No       |
| **Knowledge Graph** | `code-graph-builder`            | Updates the knowledge graph with nodes and relationships based on code analysis (files, methods, commits).        | No       |
|                     | `concept-pair-sampler-agent`    | Selects a random pair of unrelated concepts from the knowledge graph.                                             | No       |
|                     | `cypher-query-generator`        | Translates a natural language question into a Cypher query for the knowledge graph.                               | No       |
|                     | `knowledge-aggregator`          | Interprets the results of a Cypher query and generates a natural language answer.                                 | No       |
|                     | `test-linker`                   | Links test classes to production code classes based on import analysis.                                           | No       |
| **MLOps**           | `prompt-test-manager-agent`     | Orchestrates an A/B test for a new version of a prompt.                                                           | No       |
| **Orchestration**   | `human-in-the-loop-gate-agent`  | Pauses a plan's execution and waits for human approval for the next step. Takes 'actionToApprove' as an argument. | **Yes**  |
|                     | `plan-validator-agent`          | Validates a generated workflow DAG for correctness: existence of agents, valid dependencies, no cycles.           | No       |
| **RAG**             | `document-enhancer`             | Generates a summary, keywords, and KVI for a document, updating its metadata.                                     | No       |
|                     | `knowledge-router-agent`        | Analyzes a query and selects the most relevant knowledge domain(s) for the search.                                | No       |
|                     | `openapi-agent`                 | Answers questions about an OpenAPI specification using a dynamic RAG pipeline.                                    | No       |
|                     | `query-profiler-agent`          | Analyzes a query and determines its semantic profile (type, search scope).                                        | No       |
| **Refactoring**     | `prompt-refinement-agent`       | Analyzes inefficiency and suggests improvements for a prompt.                                                     | No       |
|                     | `self-modification-agent`       | Applies a diff patch to a file in the project's source code.                                                      | **Yes**  |
|                     | `test-smell-refactorer`         | Analyzes automated test code for 'smells' and suggests a refactored version.                                      | No       |
| **Security**        | `dast-test-generator`           | Generates code for negative API tests for modified controllers.                                                   | No       |
|                     | `persona-generator`             | Generates a set of attacker and legitimate personas based on RBAC rules.                                          | No       |
|                     | `security-log-analyzer`         | Analyzes application logs for anomalies indicating security problems.                                             | No       |
|                     | `security-risk-scorer`          | Audits modified code for security and compliance risks (OWASP, GDPR).                                             | No       |
| **Testing**         | `checklist-generator`           | Generates a checklist for manual testing from a feature description.                                              | No       |
|                     | `cross-validator-agent`         | Compares evidence from different sources and finds contradictions.                                                | No       |
|                     | `e2e-flow-synthesizer`          | Synthesizes a Java/Playwright/RestAssured E2E test from a user story description.                                 | No       |
|                     | `experiment-analysis-agent`     | Analyzes the results of an A/B test and declares a winner.                                                        | No       |
|                     | `experiment-manager-agent`      | Orchestrates the execution of A/B tests for different RAG configurations.                                         | No       |
|                     | `feedback-to-test-converter`    | Analyzes negative feedback and creates a new test for the 'golden dataset'.                                       | No       |
|                     | `flaky-test-detector`           | Detects 'flaky' tests by comparing current and baseline test reports.                                             | No       |
|                     | `pr-test-coverage-gate`         | Checks if tests were found for the changed files in a Pull Request.                                               | No       |
|                     | `spec-to-test-generator`        | Generates Java/RestAssured/JUnit5 code for an API test based on an OpenAPI specification.                         | No       |
|                     | `test-case-deduplicator`        | Finds semantically similar (duplicate) test cases in the knowledge base.                                          | No       |
|                     | `test-case-generator`           | Generates structured test cases from a text description of requirements.                                          | No       |
|                     | `test-gap-analyzer`             | Analyzes Git changes and finds source code files for which tests were not updated.                                | No       |
|                     | `test-generator`                | Generates JUnit 5/Mockito tests for modified public methods in a Java class.                                      | No       |
|                     | `test-prioritizer`              | Analyzes a git diff and prioritizes tests to run in CI/CD using semantic search.                                  | No       |
|                     | `test-scenario-generator-agent` | Generates descriptions for negative and edge-case test cases.                                                     | No       |
|                     | `test-verifier`                 | Analyzes and assesses the code quality of an automated test in Java.                                              | No       |
| **Visualization**   | `chart-generator-agent`         | Generates code for a Mermaid.js diagram based on aggregated data.                                                 | No       |
|                     | `data-summarizer-agent`         | Aggregates raw JSON data into a simple structure for plotting.                                                    | No       |
|                     | `mermaid-diagram-generator`     | Generates Mermaid.js diagram code from a structured dependency graph.                                             | No       |
| **XAI**             | `error-handler-agent`           | Diagnoses an error in another agent's operation and generates a plan to fix it.                                   | No       |
|                     | `simulation-analysis-agent`     | Analyzes simulation results and generates a report with conclusions.                                              | No       |
|                     | `suggestion-agent`              | Suggests fixes for code that violates architectural rules.                                                        | No       |
|                     | `summarizer-agent`              | Creates a summary for the provided text.                                                                          | No       |