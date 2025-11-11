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

| Agent                         | Purpose                                                                | Layer |
|:------------------------------|:-----------------------------------------------------------------------|:------|
| `hypothetical-scenario-agent` | Simulates future 'emotional states' in response to hypothetical goals. | L6    |

## L5: Executive Governors

| Agent                           | Purpose                                                                                               | Layer |
|:--------------------------------|:------------------------------------------------------------------------------------------------------|:------|
| `ExecutiveGovernorAgent`        | Analyzes a business goal and delegates its execution to the appropriate L4 orchestrator.              | L5    |
| `architectural-health-governor` | Analyzes architectural metrics and forms a technical roadmap.                                         | L5    |
| `engineering-velocity-governor` | Analyzes SDLC metrics and generates a report on engineering efficiency.                               | L5    |
| `federated-insights-agent`      | Analyzes and compares quality metrics across all projects, generating a strategic report.             | L5    |
| `product-portfolio-strategist`  | Aggregates market analysis and user feedback into a unified product strategy.                         | L5    |
| `roi-synthesizer-agent`         | Aggregates all financial, engineering, and product metrics to calculate ROI and form recommendations. | L5    |
| `strategic-initiative-planner`  | Analyzes the federated report and forms a strategic plan for the quarter.                             | L5    |

## L4: Orchestrators & Commanders

| Agent                             | Purpose                                                                                                    | Layer |
|:----------------------------------|:-----------------------------------------------------------------------------------------------------------|:------|
| `analogy-engine-agent`            | Searches for analogies to a given problem in other knowledge domains and proposes creative solutions.      | L4    |
| `architecture-review-synthesizer` | Aggregates all quality reports into a single architectural verdict.                                        | L4    |
| `autonomous-developer-agent`      | Orchestrates the full development cycle: writing generated code, compiling, running tests, and committing. | L4    |
| `autonomous-maintenance-agent`    | Autonomously analyzes the project's health, identifies technical debt, and creates tasks to address it.    | L4    |
| `canary-decision-orchestrator`    | Takes a canary analysis report and a policy, then generates and executes an action plan.                   | L4    |
| `cross-system-negotiator-agent`   | Orchestrates complex cross-system interactions, such as notifying a commit author about a regression.      | L4    |
| `incident-commander-agent`        | Plans and launches an incident response workflow.                                                          | L4    |
| `knowledge-consistency-guardian`  | Proactively searches for contradictions between similar documents in the knowledge base.                   | L4    |
| `observability-director-agent`    | Analyzes distributed tracing data and identifies bottlenecks.                                              | L4    |
| `policy-guardian-agent`           | Aggregates all violation reports and provides a final compliance verdict.                                  | L4    |
| `prioritization-agent`            | Analyzes comprehensive project health reports and generates a prioritized backlog.                         | L4    |
| `root-cause-analyzer`             | Analyzes stack traces, code diffs, and logs to determine the root cause of test failures.                  | L4    |
| `test-data-ops-orchestrator`      | Analyzes a request for test data and orchestrates its generation.                                          | L4    |

## L3: Specialists

| Category            | Agent                            | Purpose                                                                                             | Layer |
|:--------------------|:---------------------------------|:----------------------------------------------------------------------------------------------------|:------|
| **Analytics**       | `code-quality-impact-estimator`  | Assesses regression and tech debt risk by analyzing static code metrics and defect history.         | L3    |
|                     | `customer-impact-analyzer`       | Analyzes code diffs and commit history to assess the impact on users.                               | L3    |
|                     | `defect-economics-modeler`       | Estimates the cost of remediation and the cost of inaction for a defect or risky code.              | L3    |
|                     | `impact-analyzer`                | Analyzes code changes and predicts their impact on other system components.                         | L3    |
| **Architecture**    | `arch-consistency-mapper`        | Compares modified code with a reference architecture and finds deviations.                          | L3    |
| **Code Generation** | `api-contract-agent`             | Generates code for DTOs and a RestController endpoint based on a User Story.                        | L3    |
|                     | `component-scaffold-agent`       | Generates a React component scaffold (TSX, hook, types, css) based on a User Story.                 | L3    |
|                     | `data-model-agent`               | Generates code for an R2DBC Entity and a Flyway SQL migration based on a User Story.                | L3    |
|                     | `service-layer-agent`            | Generates code for a method in a @Service based on a User Story.                                    | L3    |
| **Compliance**      | `geo-legal-navigator`            | Checks code for compliance with geo-specific legal regulations (GDPR, CCPA).                        | L3    |
| **Contracts**       | `data-contract-enforcer`         | Compares two versions of a DTO and identifies breaking changes in the contract.                     | L3    |
| **Knowledge Graph** | `concept-extractor-agent`        | Extracts abstract concepts from text and updates the hyper-knowledge graph.                         | L3    |
|                     | `dependency-graph-agent`         | Analyzes pom.xml and builds the project's dependency graph in Neo4j.                                | L3    |
| **Performance**     | `performance-bottleneck-finder`  | Analyzes code for known performance anti-patterns (e.g., N+1 queries).                              | L3    |
|                     | `performance-predictor-agent`    | Predicts the impact of code changes on performance (latency, CPU, memory).                          | L3    |
| **Security**        | `auth-risk-detector`             | Analyzes a list of RBAC/ACL rules and identifies potential security risks.                          | L3    |
|                     | `auth-test-builder`              | Generates Java/RestAssured tests to verify extracted authorization rules.                           | L3    |
|                     | `fuzzing-test-generator`         | Generates Java/RestAssured code for an RBAC Fuzzing test simulating an IDOR attack.                 | L3    |
|                     | `rbac-extractor`                 | Extracts RBAC/ACL rules from modified Java files using an LLM.                                      | L3    |
|                     | `sast-agent`                     | Performs static security scanning (SAST) on modified Java code for vulnerabilities.                 | L3    |
|                     | `security-report-aggregator`     | Aggregates reports from all security scanners into a single, prioritized report.                    | L3    |
| **Strategy**        | `feature-gap-analyzer`           | Compares our product's features with a competitor's and finds gaps.                                 | L3    |
|                     | `refactoring-strategist`         | Analyzes repository health reports and suggests strategic refactoring initiatives.                  | L3    |
|                     | `sprint-planner`                 | Analyzes bug patterns and forms a plan for the sprint.                                              | L3    |
| **Testing**         | `adversarial-tester`             | Analyzes an existing test and generates negative and edge-case tests for missed scenarios.          | L3    |
|                     | `auto-test-generator-agent`      | Generates an integration test (WebTestClient) for a new API endpoint.                               | L3    |
|                     | `contract-test-generator`        | Generates a Java/RestAssured API test based on an OpenAPI specification.                            | L3    |
|                     | `self-improving-test-designer`   | Generates JUnit 5 tests using the best examples from the existing codebase.                         | L3    |
|                     | `test-debt-analyzer`             | Analyzes various sources and compiles a comprehensive report on test technical debt.                | L3    |
|                     | `test-designer`                  | Generates a positive 'happy path' test case based on requirements.                                  | L3    |
| **UI/UX**           | `accessibility-auditor`          | Analyzes HTML code for accessibility (a11y) violations and generates a report.                      | L3    |
|                     | `hierarchical-checklist-builder` | Builds a hierarchical, context-rich testing plan.                                                   | L3    |
|                     | `user-behavior-simulator`        | Simulates an E2E scenario by controlling a browser based on a high-level goal.                      | L3    |
|                     | `ux-heuristics-evaluator`        | Evaluates HTML code against Jakob Nielsen's 10 usability heuristics.                                | L3    |
| **XAI**             | `explainer-agent`                | Explains a given technical context (e.g., another agent's report) in response to a user's question. | L3    |
|                     | `requirement-tracer-agent`       | Analyzes generated tests, links them to requirements, and finds coverage gaps.                      | L3    |
|                     | `test-mentor-bot`                | Acts as an AI mentor, providing a detailed code review for an automated test.                       | L3    |

## L2: Tools

| Category            | Agent                           | Purpose                                                                                                           | Requires Approval? | Layer |
|:--------------------|:--------------------------------|:------------------------------------------------------------------------------------------------------------------|:-------------------|:------|
| **Analytics**       | `canary-analyzer`               | Analyzes baseline and canary metrics, performs statistical analysis, and makes a Go/No-Go decision.               | No                 | L2    |
|                     | `cicd-metrics-fetcher`          | Collects DORA metrics from the CI/CD system.                                                                      | No                 | L2    |
|                     | `cloud-cost-fetcher`            | Collects data on cloud infrastructure costs.                                                                      | No                 | L2    |
|                     | `dependency-graph-builder`      | Parses build files and builds a dependency graph.                                                                 | No                 | L2    |
|                     | `flakiness-tracker`             | Analyzes run history to identify flaky tests.                                                                     | No                 | L2    |
|                     | `git-metrics-fetcher`           | Collects metrics on Pull Requests from Git.                                                                       | No                 | L2    |
|                     | `interaction-analyzer`          | Analyzes execution logs and finds inefficiency patterns.                                                          | No                 | L2    |
|                     | `jira-metrics-fetcher`          | Collects task lifecycle metrics (Cycle Time) from Jira.                                                           | No                 | L2    |
|                     | `metrics-fetcher-agent`         | Simulates the collection of historical metrics (CPU, Memory) from a monitoring system.                            | No                 | L2    |
|                     | `test-metrics-analyzer`         | Analyzes historical test metrics, identifies trends, and generates a report.                                      | No                 | L2    |
|                     | `test-metrics-collector`        | Parses JUnit XML and saves metrics to the database.                                                               | No                 | L2    |
|                     | `trace-collector-agent`         | Collects (simulates) distributed tracing data for a given requestId.                                              | No                 | L2    |
|                     | `user-feedback-clusterer`       | Analyzes and clusters raw user feedback by topic.                                                                 | No                 | L2    |
|                     | `user-feedback-fetcher`         | Collects negative feedback and 'knowledge gaps' from the DB for a given period.                                   | No                 | L2    |
| **Bug Analysis**    | `bug-duplicate-detector`        | Finds semantically similar bug reports and identifies duplicates.                                                 | No                 | L2    |
|                     | `bug-report-enhancer`           | Enriches and structures a 'raw' bug report, adding context and searching for duplicates.                          | No                 | L2    |
|                     | `bug-report-summarizer`         | Analyzes and structures the 'raw' text of a bug report.                                                           | No                 | L2    |
|                     | `bug-repro-script-generator`    | Generates Java/RestAssured API test code to reproduce a bug.                                                      | No                 | L2    |
| **CI/CD**           | `ci-trigger`                    | Triggers a job in a CI/CD system (e.g., Jenkins, GitHub Actions) with specified parameters.                       | **Yes**            | L2    |
|                     | `compiler-agent`                | Runs the project build process (./gradlew build) and returns the compilation result.                              | No                 | L2    |
|                     | `deployment-rollback-agent`     | Triggers a CI/CD job to roll back the latest release to a stable version.                                         | **Yes**            | L2    |
|                     | `git-commit-agent`              | Creates a new branch, adds specified files, and makes a commit with a given message.                              | **Yes**            | L2    |
|                     | `pull-request-creator-agent`    | Creates a Pull Request in GitHub from a specified branch to 'main'.                                               | **Yes**            | L2    |
| **Code Analysis**   | `code-parser`                   | Parses a Java file, extracts public methods, and links them to the latest commits (git blame).                    | No                 | L2    |
|                     | `code-refactoring-agent`        | Computes a diff patch in unified format between two blocks of text.                                               | No                 | L2    |
|                     | `git-inspector`                 | Determines the list of changed files between two Git references (commits, branches).                              | No                 | L2    |
| **Compliance**      | `compliance-report-generator`   | Aggregates all collected evidence and generates a final audit report.                                             | No                 | L2    |
|                     | `privacy-compliance-checker`    | Checks modified code for compliance with privacy policies (GDPR, CCPA).                                           | No                 | L2    |
|                     | `requirement-linker`            | Analyzes commits and links them to tasks (requirements).                                                          | No                 | L2    |
|                     | `sca-compliance-agent`          | Checks the project's dependency licenses for compliance with company policy.                                      | No                 | L2    |
| **Contracts**       | `spec-drift-sentinel`           | Detects discrepancies between an OpenAPI specification and the implemented endpoints in the code.                 | No                 | L2    |
| **Data Generation** | `data-generator`                | Generates large volumes of synthetic data that are statistically identical to a source dataset.                   | No                 | L2    |
|                     | `data-subset-masker`            | Generates SQL to create a representative subset of data and masks PII within it.                                  | **Yes**            | L2    |
|                     | `dp-synthetic-data-generator`   | Creates statistically-relevant synthetic data with differential privacy (DP) guarantees.                          | No                 | L2    |
|                     | `synthetic-data-builder`        | Generates realistic mock data in JSON format based on a Java class definition.                                    | No                 | L2    |
| **File System**     | `file-system-agent`             | Performs secure read and write file operations within the project directory.                                      | **Yes**            | L2    |
| **FinOps**          | `llm-cost-analyzer`             | Calculates the cost of LLM usage based on logs.                                                                   | No                 | L2    |
| **Integrations**    | `jira-fetcher`                  | Retrieves task details (summary, description, status) from Jira by its key.                                       | No                 | L2    |
|                     | `jira-ticket-creator`           | Creates a new ticket in Jira with specified parameters (title, description, labels).                              | **Yes**            | L2    |
|                     | `slack-notifier-agent`          | Sends a direct message to a user in Slack.                                                                        | No                 | L2    |
|                     | `web-crawler`                   | Extracts the text content of a web page by its URL.                                                               | No                 | L2    |
| **Knowledge Base**  | `consistency-checker`           | Gathers evidence from all knowledge sources to verify a claim.                                                    | No                 | L2    |
|                     | `curation-action-agent`         | Creates a Jira task to fix a contradiction in the knowledge base.                                                 | **Yes**            | L2    |
|                     | `curation-candidate-finder`     | Finds documents in the knowledge base that require curation (e.g., without a KVI score).                          | No                 | L2    |
|                     | `knowledge-gap-fetcher`         | Retrieves all user queries from the database that the system could not answer.                                    | No                 | L2    |
| **Knowledge Graph** | `code-graph-builder`            | Updates the knowledge graph with nodes and relationships based on code analysis (files, methods, commits).        | No                 | L2    |
|                     | `concept-pair-sampler-agent`    | Selects a random pair of unrelated concepts from the knowledge graph.                                             | No                 | L2    |
|                     | `cypher-query-generator`        | Translates a natural language question into a Cypher query for the knowledge graph.                               | No                 | L2    |
|                     | `knowledge-aggregator`          | Interprets the results of a Cypher query and generates a natural language answer.                                 | No                 | L2    |
|                     | `test-linker`                   | Links test classes to production code classes based on import analysis.                                           | No                 | L2    |
| **MLOps**           | `prompt-test-manager-agent`     | Orchestrates an A/B test for a new version of a prompt.                                                           | No                 | L2    |
| **Orchestration**   | `human-in-the-loop-gate-agent`  | Pauses a plan's execution and waits for human approval for the next step. Takes 'actionToApprove' as an argument. | **Yes**            | L2    |
|                     | `plan-validator-agent`          | Validates a generated workflow DAG for correctness: existence of agents, valid dependencies, no cycles.           | No                 | L2    |
| **RAG**             | `document-enhancer`             | Generates a summary, keywords, and KVI for a document, updating its metadata.                                     | No                 | L2    |
|                     | `knowledge-router-agent`        | Analyzes a query and selects the most relevant knowledge domain(s) for the search.                                | No                 | L2    |
|                     | `openapi-agent`                 | Answers questions about an OpenAPI specification using a dynamic RAG pipeline.                                    | No                 | L2    |
|                     | `query-profiler-agent`          | Analyzes a query and determines its semantic profile (type, search scope).                                        | No                 | L2    |
| **Refactoring**     | `prompt-refinement-agent`       | Analyzes inefficiency and suggests improvements for a prompt.                                                     | No                 | L2    |
|                     | `self-modification-agent`       | Applies a diff patch to a file in the project's source code.                                                      | **Yes**            | L2    |
|                     | `test-smell-refactorer`         | Analyzes automated test code for 'smells' and suggests a refactored version.                                      | No                 | L2    |
| **Security**        | `dast-test-generator`           | Generates code for negative API tests for modified controllers.                                                   | No                 | L2    |
|                     | `persona-generator`             | Generates a set of attacker and legitimate personas based on RBAC rules.                                          | No                 | L2    |
|                     | `security-log-analyzer`         | Analyzes application logs for anomalies indicating security problems.                                             | No                 | L2    |
|                     | `security-risk-scorer`          | Audits modified code for security and compliance risks (OWASP, GDPR).                                             | No                 | L2    |
| **Testing**         | `checklist-generator`           | Generates a checklist for manual testing from a feature description.                                              | No                 | L2    |
|                     | `cross-validator-agent`         | Compares evidence from different sources and finds contradictions.                                                | No                 | L2    |
|                     | `e2e-flow-synthesizer`          | Synthesizes a Java/Playwright/RestAssured E2E test from a user story description.                                 | No                 | L2    |
|                     | `experiment-analysis-agent`     | Analyzes the results of an A/B test and declares a winner.                                                        | No                 | L2    |
|                     | `experiment-manager-agent`      | Orchestrates the execution of A/B tests for different RAG configurations.                                         | No                 | L2    |
|                     | `feedback-to-test-converter`    | Analyzes negative feedback and creates a new test for the 'golden dataset'.                                       | No                 | L2    |
|                     | `flaky-test-detector`           | Detects 'flaky' tests by comparing current and baseline test reports.                                             | No                 | L2    |
|                     | `pr-test-coverage-gate`         | Checks if tests were found for the changed files in a Pull Request.                                               | No                 | L2    |
|                     | `spec-to-test-generator`        | Generates Java/RestAssured/JUnit5 code for an API test based on an OpenAPI specification.                         | No                 | L2    |
|                     | `test-case-deduplicator`        | Finds semantically similar (duplicate) test cases in the knowledge base.                                          | No                 | L2    |
|                     | `test-case-generator`           | Generates structured test cases from a text description of requirements.                                          | No                 | L2    |
|                     | `test-gap-analyzer`             | Analyzes Git changes and finds source code files for which tests were not updated.                                | No                 | L2    |
|                     | `test-generator`                | Generates JUnit 5/Mockito tests for modified public methods in a Java class.                                      | No                 | L2    |
|                     | `test-prioritizer`              | Analyzes a git diff and prioritizes tests to run in CI/CD using semantic search.                                  | No                 | L2    |
|                     | `test-scenario-generator-agent` | Generates descriptions for negative and edge-case test cases.                                                     | No                 | L2    |
|                     | `test-verifier`                 | Analyzes and assesses the code quality of an automated test in Java.                                              | No                 | L2    |
| **Visualization**   | `chart-generator-agent`         | Generates code for a Mermaid.js diagram based on aggregated data.                                                 | No                 | L2    |
|                     | `data-summarizer-agent`         | Aggregates raw JSON data into a simple structure for plotting.                                                    | No                 | L2    |
|                     | `mermaid-diagram-generator`     | Generates Mermaid.js diagram code from a structured dependency graph.                                             | No                 | L2    |
| **XAI**             | `error-handler-agent`           | Diagnoses an error in another agent's operation and generates a plan to fix it.                                   | No                 | L2    |
|                     | `simulation-analysis-agent`     | Analyzes simulation results and generates a report with conclusions.                                              | No                 | L2    |
|                     | `suggestion-agent`              | Suggests fixes for code that violates architectural rules.                                                        | No                 | L2    |
|                     | `summarizer-agent`              | Creates a summary for the provided text.                                                                          | No                 | L2    |