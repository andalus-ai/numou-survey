# Numou Survey Domain–Capability Matrix

| Capability | Owns | Reuses / integrates | Status |
|---|---|---|---|
| Survey authoring | Survey, section, question definitions and draft validation | Foundation IDs/value primitives | Partial; verify against source/tests |
| Question engine | Question types, answer semantics, deterministic conditions | None; keep core independent | Partial |
| Publication/versioning | Readiness, immutable published version and lifecycle | History for audit projection | Partial; preserve version-response linkage |
| Respondent sessions | Access session, progress, resume and submit | Identity when identified; Security for scoped tokens | Incomplete |
| Assessment | Attempts, grading, rubrics and certificates | Document for certificates | Partial quiz/scoring foundation |
| Distribution | Invitations, reminders and public links | Messaging, Notification, Identity | Incomplete |
| Persistence | Durable tenant-scoped repositories and migrations | Foundation persistence conventions | In-memory adapter only in active reactor |
| Security | Authorization policies and trusted tenant context | Numou Identity and Security | Incomplete; legacy adapter excluded |
| File evidence | Upload references and access policies | Asset / Document | Incomplete |
| Survey analytics | Survey-specific aggregates and exports | Analytics read models | Partial |
| Audit/history | Survey change and submission audit contracts | Numou History | Incomplete |
| Workflow | Evaluation/approval trigger contracts | Numou Workflow | Integration not implemented |
| Localization | Localized labels, descriptions and content fallback | Foundation locale conventions | Incomplete / verify source |
| Presentation | Respondent UI/report rendering | Alhambra or consuming application UI | Legacy adapter excluded |

## Dependency policy
Survey must not reimplement identity, tenant provisioning, document storage, notification delivery, workflow execution, or general-purpose analytics. Integrations must be optional and contract-based.
