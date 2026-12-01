# Spring AI Jira Agent

A Spring Boot application that turns Jira issues into validated code changes. It retrieves Jira and Confluence context, searches indexed code and documentation in PGVector, asks an Ollama or OpenAI model to produce Java/Spring changes, runs Maven tests in an isolated Git worktree, and pushes passing changes to GitHub as a feature branch.

## What it does

- Reads a Jira issue and extracts its summary, description, labels, component/module hint, and reporter.
- Sanitizes Jira text and limits description size to keep prompts manageable.
- Maintains a RAG index of:
  - Java source and YAML files from a local repository.
  - Confluence pages from a configured Atlassian space.
- Retrieves relevant code and tagged Confluence context for a Jira ticket.
- Supports multiple LLM providers and models:
  - Ollama for local models.
  - OpenAI for hosted models.
- Lets a caller select the provider/model with request parameters or headers.
- Supports Jira labels such as `llm:ollama`, `llm:ollama:deepseek-coder-v2`, and `llm:openai`.
- Stores per-user provider/model preferences in Redis.
- Uses primary-model and escalation rules for validation retries and complex/security modules.
- Enforces per-ticket and per-module distributed locks through Redis.
- Applies model-generated file changes to a Git worktree and runs `mvn test` in isolation.
- Retries failed validation up to a configurable number of attempts and sends Maven error context back to the model.
- Creates a GitHub branch and commits each changed file after validation succeeds.
- Comments on the Jira issue with the branch name, model used, token usage, and validation outcome.
- Tracks ticket token usage and aborts when configured limits are exceeded.

## Available REST API

The base URL is `http://localhost:8080` when running locally.

### Trigger a Jira workflow

```http
POST /api/v1/workflows/jira/{issueKey}
```

Optional query parameters:

```text
provider=ollama
model=qwen2.5-coder:7b
```

Optional headers:

```text
X-LLM-Provider: openai
X-LLM-Model: gpt-4o
```

Example:

```bash
curl -X POST "http://localhost:8080/api/v1/workflows/jira/PROJ-123?provider=ollama&model=qwen2.5-coder:7b"
```

The response includes status, branch name, model used, token usage, and a message. Possible status values include:

- `COMPLETED`
- `VALIDATION_FAILED`
- `ABORTED_TOKEN_LIMIT`
- `ABORTED_TASK_TOKEN_LIMIT`
- `SKIPPED_DUPLICATE`
- `MODULE_BUSY`

### List active providers

```http
GET /api/v1/workflows/providers
```

### List configured model options

```http
GET /api/v1/llm/options
```

### Save a user preference

```http
PUT /api/v1/llm/preferences/{userId}?provider=ollama&model=qwen2.5-coder:7b&lockChoice=false
```

Set `lockChoice=true` to prevent automatic escalation for that user preference.

### Ingest code

```http
POST /api/v1/rag/ingest/code?tag=default
```

The source is the repository configured by `agent.workspace-repo`. Only `.java` and `.yml` files are ingested. Target and Git directories are excluded.

### Ingest Confluence pages

```http
POST /api/v1/rag/ingest/confluence?spaceId=MYSPACE&tag=payments
```

## Requirements

- Java 21
- Maven 3.9+
- Docker and Docker Compose, for the recommended setup
- Git
- PostgreSQL/PGVector
- Redis
- Ollama or OpenAI access
- Jira account and API token
- GitHub token with permission to read and create repository branches and files
- Confluence API access if Confluence ingestion is enabled

## Configuration

At minimum, configure these environment variables:

| Variable | Purpose |
|---|---|
| `OPENAI_API_KEY` | OpenAI API authentication |
| `JIRA_BASE_URL` | Jira Cloud base URL, for example `https://example.atlassian.net` |
| `JIRA_EMAIL` | Jira/Confluence account email |
| `JIRA_API_TOKEN` | Jira API token |
| `CONFLUENCE_BASE_URL` | Optional; defaults to `JIRA_BASE_URL` |
| `CONFLUENCE_EMAIL` | Optional; defaults to `JIRA_EMAIL` |
| `CONFLUENCE_API_TOKEN` | Optional; defaults to `JIRA_API_TOKEN` |
| `GITHUB_TOKEN` | GitHub API token |
| `GITHUB_OWNER` | GitHub organization or username |
| `GITHUB_REPO` | Target repository name |
| `DB_HOST` | PostgreSQL host; defaults to `localhost` |
| `DB_NAME` | Database name; defaults to `jira_agent` |
| `DB_USER` | Database username; defaults to `postgres` |
| `DB_PASS` | Database password; defaults to `postgres` |
| `REDIS_HOST` | Redis host; defaults to `localhost` |
| `REDIS_PORT` | Redis port; defaults to `6379` |
| `OLLAMA_BASE_URL` | Ollama URL; defaults to `http://localhost:11434` |

The application defaults and model lists are in `src/main/resources/application.yml`.

## Run with Docker Compose

1. Create a repository directory under `workspace/base-repo`:

   ```bash
   mkdir workspace
   git clone <your-target-repository-url> workspace/base-repo
   ```

2. Create a `.env` file in the project root:

   ```dotenv
   OPENAI_API_KEY=
   JIRA_BASE_URL=https://example.atlassian.net
   JIRA_EMAIL=user@example.com
   JIRA_API_TOKEN=...
   GITHUB_TOKEN=...
   GITHUB_OWNER=example-owner
   GITHUB_REPO=example-repo
   ```

3. Start the services:

   ```bash
   docker compose up --build
   ```

4. Pull an Ollama model if it is not already available:

   ```bash
   docker exec -it springai-jira-agent-v6-ollama-1 ollama pull qwen2.5-coder:7b
   ```

   The container name may differ. Use `docker compose ps` to find it.

5. Ingest code and Confluence documentation:

   ```bash
   curl -X POST "http://localhost:8080/api/v1/rag/ingest/code?tag=default"
   curl -X POST "http://localhost:8080/api/v1/rag/ingest/confluence?spaceId=MYSPACE&tag=default"
   ```

## Run locally

Start PostgreSQL with PGVector and Redis, then run:

```bash
mvn spring-boot:run
```

Set `agent.workspace-repo` to a local Git checkout when not using Docker. The repository must exist on the host and Maven must be available in the process environment.

## Configuration notes

- Default primary provider: `ollama`
- Default primary model: `qwen2.5-coder:7b`
- Default escalation provider/model: `openai` / `gpt-4o`
- Maximum validation attempts: `2`
- Validation timeout: `3` minutes
- Maximum prompt: `6000` tokens
- Maximum task: `10000` tokens
- Ticket lock TTL: `15` minutes
- Module lock TTL: `10` minutes

Security modules and modules labeled `complex` are escalated to the configured OpenAI model on the first attempt. Later validation attempts also escalate unless escalation is disabled by a preference or explicit request.

## Limitations

- Execution & Validation Scope
	- Prototype reliability (LLM output is not guaranteed correct or safe).
	- Validation covers unit compilation and mvn test in an isolated worktree only (no integration, security, performance, or deployment suites).
	- Tailored to Java/Spring Boot repositories (Code RAG indexes .java and .yml files only).
	- Host OS assumptions (/tmp/workspaces pathing and git/mvn required on PATH).
- Jira, Confluence & GitHub Integrations
	- Jira ingestion reads only summary, description (ADF flattened and capped at 2,500 chars), components, labels, and reporter (ignores attachments/custom fields).
	- Hard-coded example accountId mapping in JiraClientService (must be externalized for production).
	- Confluence ingestion fetches up to 50 pages per call without cursor pagination.
	- GitHub pushes direct file commits to a new feature branch (no PR creation, auto-rebasing, conflict resolution, or rollback if a multi-file commit fails mid-way; duplicate branch names fail).
- Security & Sandboxing
	- REST endpoints lack authentication/authorization (must sit behind an API gateway or Spring Security).
	- Worktree validation blocks path traversal (..) and strips env vars containing TOKEN, KEY, or PASS, but runs on the host JVM container without full container/OS sandboxing.
- Infrastructure, Locking & LLM Dependencies
	- Hard dependency on Redis for preferences, token counters, and distributed locks (long-running jobs exceeding lock TTL can overlap; active branch sets expire after 7 days without webhook cleanup).
	- Embeddings are pinned to OpenAI text-embedding-3-small (requires a valid OPENAI_API_KEY for vector search even when chat uses local Ollama).
	- Model allowlists are validated against application.yml, but Ollama service health and pre-pulled model availability are not pre-checked before execution.

## Development

Build the application:

```bash
mvn clean package
```

Run tests:

```bash
mvn test
```

The repository may not contain tests beyond the application build itself; successful Maven test validation depends on the target repository used in `agent.workspace-repo`.
