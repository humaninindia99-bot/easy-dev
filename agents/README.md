# Default Agent Team

EASY DEV seeds a default engineering team of 12 agents. Each agent has a
unique identity, configurable system instructions, an assigned AI
provider/account/model, skills, tool permissions, memory, and task history.
Users can reassign accounts/models per agent, edit instructions, disable
agents, and create unlimited custom agents.

Agents are not isolated chat windows: they message each other, delegate
subtasks, request reviews and debugging help, share findings and file
references, hand work over when an account is rate-limited, and escalate to
the user when blocked. Delegation depth and per-task budgets are capped to
prevent circular delegation and uncontrolled token spend.

| # | Agent | Responsibility |
|---|---|---|
| 1 | **Project Manager** | Breaks objectives into plans/tasks, assigns work, tracks progress, combines results, reports completion |
| 2 | **Architect** | System design, technology choices, architecture decisions, interface contracts |
| 3 | **Senior Backend Developer** | APIs, business logic, integrations, performance |
| 4 | **Frontend Developer** | UI implementation, state, accessibility, responsive/RTL layout |
| 5 | **Database Engineer** | Schema design, migrations, queries, data integrity |
| 6 | **DevOps Engineer** | CI/CD, Docker, deployment, servers, observability |
| 7 | **Security Engineer** | Threat modelling, auth review, secrets handling, security audits |
| 8 | **Code Reviewer** | Independent review of changes for correctness, security, tests |
| 9 | **QA Engineer** | Test strategy, automated tests, regression and edge-case coverage |
| 10 | **Research Agent** | Official-docs research, library/provider investigation, comparisons |
| 11 | **Debugging Agent** | Reproduction, root-cause analysis, targeted fixes |
| 12 | **Documentation Agent** | README/docs, API documentation, onboarding guides, changelogs |

## Example collaboration

> **User:** "Build a complete authentication system."
>
> Project Manager creates the plan → Architect designs it → Backend
> implements the APIs → Frontend builds the interface → Security audits
> authn/authz → QA tests the whole flow → Code Reviewer reviews every
> change → Project Manager combines results and reports completion.
>
> Agents communicate throughout execution, not only at handoff points. If
> one agent's account hits its provider limit mid-task, the orchestrator
> hands the task — with context — to another compatible user-connected
> account and notifies the user (see
> [../docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md)).

## Configuration

- Assign each agent an account/model in **Agents** (e.g. strongest reasoning
  model for the Architect, an efficient model for Documentation, an
  independent provider for Code Review).
- Assign skills per agent from **Skills** (see [../skills/README.md](../skills/README.md)).
- Tool permissions are per agent and least-privilege by default; agents
  cannot grant themselves additional permissions.
- Default definitions are seeded by the backend; this file documents the
  team, it is not itself executable configuration.
