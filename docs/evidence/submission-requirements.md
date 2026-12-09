# Submission requirements

The five things that the course requires at submission and presentation, and where each one is met.

> **Status:** current · **Checked:** 9 December 2026 against the documentation at `5f3f257` and the repository on
> GitHub. The project board was not checked.

## In short

- Four of the five requirements are met in the repository, and each row below leads to the proof.
- The fifth, tracking of the work, is met for activities and only partly for who did what.
- The requirement text was given in Slovenian; the table gives it in English.

## The requirements

| # | Requirement | State | Proof |
| --- | --- | --- | --- |
| 1 | The system must not run only on localhost | Met | The [hosted demo](https://dotaops-frontend.vercel.app) and its [API](https://dotaops.onrender.com/api/health) |
| 2 | Documentation with use case, sequence, activity, deployment and ER diagrams | Met | [Diagrams](../architecture/diagrams.md) |
| 3 | Another technique is allowed when it shows the same | Used | Mermaid in place of a UML tool; see below |
| 4 | Architecture decisions are explained | Met | [Decisions](../decisions/README.md): 30 records |
| 5 | Activities and the division of tasks are visible in a tracking tool | Partly | GitHub Issues; see below |

## 1. Not on localhost

| Part | Runs on |
| --- | --- |
| Frontend | Vercel |
| Backend | Render |
| Database, sign-in and files | A Supabase project |

- [Deployment](../architecture/deployment.md) has the diagram and the limits of the free plans.
- [Deploy a new version](../how-to/deploy.md) and [hosted-demo.md](../how-to/hosted-demo.md) say how it is set up.

## 2 and 3. Diagrams

| Required | Where | Drawn as |
| --- | --- | --- |
| Use case | [Use cases](../architecture/use-cases.md): two diagrams | Flowchart with actors and a system frame |
| Sequence | [Authentication](../architecture/authentication.md), [Image uploads](../features/image-uploads.md), [Notifications](../features/notifications.md): four diagrams | Sequence diagram |
| Activity | [Tournament flow](../features/tournament-flow.md): two diagrams | Flowchart with the actor in each box, and decisions |
| Deployment | [Deployment](../architecture/deployment.md) | Flowchart with hosts and protocols |
| ER diagram or schema | [Data model](../architecture/data-model.md) and three pages of the [database reference](../reference/database.md) | ER diagram |

Mermaid draws sequence, state and ER diagrams directly. It has no use case, activity or deployment diagram, so
those three are flowcharts that follow the same rules. The source of every diagram is text in the repository.

## 4. Decisions with reasons

- Each record states the context, the decision, the options that were rejected and why, and the consequences.
- Each one ends with the code, the migration or the test that shows the decision in force.
- A feature page links to the record that explains it ("Why it is built this way").

## 5. Tracking of the work

| What | Where | State on 9 December 2026 |
| --- | --- | --- |
| Activities | [Issues](https://github.com/DotaOps/DotaOps/issues) | 114 issues: 105 closed, 9 open |
| Iterations | [Milestones](https://github.com/DotaOps/DotaOps/milestones) | 7 milestones; 66 issues belong to one |
| Kinds of work | Labels | 23 labels |
| Finished work | [Pull requests](https://github.com/DotaOps/DotaOps/pulls?q=is%3Apr+is%3Amerged) | 89 merged; each names its author |

**Open point.** No issue has an assignee. Who did which task is visible from the author of each pull request and
commit, not from the issue itself. Assigning the issues, or a board with a column for each state, would close this.

## Where to look

| What | Where |
| --- | --- |
| What the system must do, with a test for each row | [Requirements and their proof](requirements.md) |
| What was measured | [Evaluation results](evaluation-results.md) |
| What is not done | [Known limits](limits.md) |
