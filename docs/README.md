# QAYYID (قَيِّد) - Documentation index

Status: the app, the issuer tool and CI exist on this branch. Design documents below describe the intent; where one disagrees with the code, the code ships. Developer overview: [architecture/OVERVIEW.md](architecture/OVERVIEW.md).
Branch: `feature/qayyid-v1` (created from `main`; `main` is untouched).

| Area | Document |
|---|---|
| Discovery | [Legacy discovery](discovery/LEGACY_DISCOVERY.md) |
| Product | [Requirements](product/PRODUCT_REQUIREMENTS.md), [Personas](product/USER_PERSONAS.md), [Journeys](product/USER_JOURNEYS.md), [**Open decisions and assumptions**](product/OPEN_DECISIONS.md) |
| Architecture | [System](architecture/SYSTEM_ARCHITECTURE.md), [Decisions (ADRs)](architecture/ARCHITECTURE_DECISIONS.md), [Ledger and database](architecture/LEDGER_AND_DATABASE_DESIGN.md), [Backup and restore](architecture/BACKUP_AND_RESTORE_DESIGN.md), [Licensing](architecture/LICENSING_DESIGN.md) |
| Design | [Design system](design/DESIGN_SYSTEM.md), [Screen specifications](design/SCREEN_SPECS.md), [mockups](design/mockups/) |
| Security | [Requirements](security/SECURITY_REQUIREMENTS.md) |
| Testing | [Strategy](testing/TEST_STRATEGY.md) |
| Roadmap | [Implementation roadmap](roadmap/IMPLEMENTATION_ROADMAP.md) |
| Risk | [Risk assessment](risk/RISK_ASSESSMENT.md) |
| Environment | [Build environment check](environment/BUILD_ENVIRONMENT.md) |

Conventions: requirement IDs `FR-*` (functional), `NFR-*` (non-functional); open decisions `OD-*`; architecture decisions `ADR-*`; risks `R-*`.
Anything not stated by the product owner in the master prompt is marked **[ASSUMPTION]** or **[OPEN]**. Nothing here is verified by running code; verification status is stated per document.
