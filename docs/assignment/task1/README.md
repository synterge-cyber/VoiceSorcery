# Task 1 — Tools for Program Understanding & Non-Owner Justification

**Project:** VoiceSorcery (Fabric mod for Minecraft 1.21.11, Java 21)  
**Baseline analysed:** tag `v1.0`, commit `d5fe5c4` (`feat(vfx): checkpoint magnitude VFX baseline`)  
**Course:** KK45103 Software Evolution Management, Semester I 2026/2027

## Individual-mode declaration

The lecturer approved completing this group assignment individually using the student's own project and without a previously authored project from an earlier semester. The non-owner lead rule is therefore satisfied through a documented self-onboarding protocol: the analysis is performed **tool-first from the baseline source**, with the existing `README.md` and `PROGRESS.md` treated as secondary material until the recovered model is complete. This reduces copying of the author's own prior explanations and preserves the cognitive purpose of inheriting an unfamiliar codebase.

## Deliverables in this folder

| File | Rubric criterion covered |
|---|---|
| [`tool-evaluation.md`](tool-evaluation.md) | Tool identification, selection criteria, and technical justification against alternatives |
| [`cognitive-rationale.md`](cognitive-rationale.md) | Cognitive model alignment: Brooks' beacons, Shneiderman's chunking, program slicing, call-graph visualisation |
| [`knowledge-transfer-plan.md`](knowledge-transfer-plan.md) | Structured knowledge dissemination plan and onboarding evidence protocol |
| [`glossary.md`](glossary.md) | Shared domain vocabulary for maintainers |
| [`evidence/baseline-inventory.md`](evidence/baseline-inventory.md) | Reproducible baseline metrics and structural inventory |
| [`evidence/session-log-template.md`](evidence/session-log-template.md) | Evidence template for the knowledge-transfer sessions |

## One-line summary

**Chosen Program Understanding Tool:** IntelliJ IDEA Ultimate structural analysis suite (Gradle project import, Project/Structure views, Call & Type Hierarchy, Find Usages, Dependency Matrix, UML class/component diagrams, Structural Search). It was selected because VoiceSorcery is a multi-source-set Java 21/Gradle Fabric project whose comprehension depends on navigating from entry points through Gradle-registered services to split client/server boundaries; IntelliJ resolves these relationships natively, whereas quality-gate, AST-library, and legacy source-browser alternatives require more setup or custom analysis for less interactive navigation.

See `tool-evaluation.md` for the justification and `cognitive-rationale.md` for how each feature supports mental-model construction.
