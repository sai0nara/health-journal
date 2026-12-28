# Data Layer

> The Room persistence layer: entities, DAOs, converters, and the repositories that own local reads and writes.

Last updated: 2026-12-25

## What lives here

The `data` and `data/local` packages hold the local persistence stack. The Room
database, its entities, its DAOs, and the type converters all live in `data/local`;
the feature repositories that orchestrate reads/writes live directly under `data`.

Repositories are the boundary the [[viewmodel-layer]] talks to. When a feature needs
to persist or query data, it goes through a repository, never directly through a DAO
from the UI layer.

## Workout session persistence

`WorkoutSession` rows carry the session lifecycle (status, timestamps, elapsed
seconds, calories) plus two structured payloads: the strength **set matrix** and the
HIIT **interval state**, both of which `JournalTypeConverters` serializes to JSON for
Room's Gson columns. Optional routine warm-up metadata is stored as nullable
columns: `warmupName`, `warmupDurationSeconds`, `warmupElapsedSeconds`, and
`warmupOutcome`. Schema changes ship as versioned migrations in `JournalDatabase.kt`
— consult that file for the current version and the migration list — and the
exported JSON schema lives under `app/schemas/`. These payloads are what the session
engine restores on crash recovery (see [[viewmodel-layer]]).

## Journal entry vitals

Journal entries carry their vitals on the entry row rather than in a separate
table: blood pressure (systolic/diastolic), heart rate, blood glucose, body
temperature, SpO2, and sleep. Values are stored in canonical metric units and
converted for display in the UI layer (see [[ui-layer]]). Health Connect imports
and manual edits write the same columns, so the latest write wins, and rows or
payloads created before the vitals columns existed read them as null after the
forward-only migration registered in `JournalDatabase.kt`.

## Profiles and record ownership

Every scoped record — journal entries, body measurements, goals, personal cards,
workout sessions, presets, and deletion tombstones — carries a `profileId` owner.
Existing rows were backfilled to the built-in `Self`/`Me` profile by the versioned
migration in `JournalDatabase.kt`; goals, personal cards, and tombstones use a
composite primary key that includes `profileId`, so the same parameter or card id
can exist under different profiles. Tags stay owned indirectly: the tag
cross-reference table has no profile column and is scoped by joining to
`journal_entries`.

`ProfileRepository` is the source of the active profile. It implements
`ActiveProfileProvider`, persists the choice through `ActiveProfileStore`, and
exposes profile CRUD plus archive/restore and permanent-delete rules. Repositories
read `activeProfileId` and switch their flows with `flatMapLatest`, while
sync/backup callers use explicit-profile methods. `RoomProfileDataEraser` performs
transactional, profile-scoped erasure and writes a deletion marker for sync.

## Key components

- **Database and DAOs.** Room is configured via the database class in
  `data/local`. Each DAO covers a domain (journal entries, body measurements, goals,
  personal card, workout sessions, and presets).
- **Entities and relations.** Entities such as `JournalEntry`, `BodyMeasurementEntry`,
  `GoalEntity`, `PersonalCard`, and `WorkoutSession` model rows; cross-reference
  tables like `EntryTagCrossRef` model many-to-many links (journal entry to tags).
- **Type converters.** `JournalTypeConverters` (and the `UnitConverter`) bridge
  non-primitive types into Room columns — media/attachment JSON, the workout set
  matrix, and the HIIT interval state.
- **Repositories.** `JournalRepository`, `BodyMeasurementRepository`, `GoalsRepository`,
  `PersonalCardRepository`, `WorkoutRepository`, `PresetRepository`, and `EatDiaryRepository` expose
  feature-scoped operations, resolving the active profile through
  `ActiveProfileProvider` and exposing explicit-profile reads for sync/backup.
- **Eat Diary storage.** Versioned Room tables in `JournalDatabase.kt` persist the
  food catalog (`FoodCatalogItem`, seeded with EN/RU staples via `BuiltInFoodCatalog`),
  immutable nutrition meal snapshots (`MealLogEntry`), hydration entries (`WaterLogEntry`),
  and per-profile portion recall (`FoodPortionMemory`). `EatDiaryRepository` pairs
  local Room lookup with `OpenFoodFactsClient` caching and maintains one consolidated
  `#Nutrition` `JournalEntry` per `(profileId, localDate)`.
- **Watch sync ledgers.** `JournalDatabase.kt` includes versioned tables
  (`processed_watch_batches` and `watch_workout_hc_ledger`) supporting idempotent
  Wearable Data Layer batch processing and at-most-once Health Connect workout
  writes on `:app`.
- **Profiles.** `ProfileRepository` owns profile lifecycle, the active-profile
  preference, and watch-binding epoch notification hooks when profiles are archived
  or deleted; profile entities/DAOs and `RoomProfileDataEraser` live alongside the
  other Room storage.

## Sync coexistence

Local writes are not duplicated into a separate store; [[sync-engine]] builds on top
of this same repository layer and Room database rather than maintaining its own copy.

## Cross-references

- [[viewmodel-layer]] — the layer above that consumes repositories.
- [[sync-engine]] — the Drive sync that reads and writes the same database.
- [[unit-tests]] — repository and DAO behavior is covered on both test stacks.

## Sources

- `app/src/main/java/com/example/healthjournal/data/local/JournalDatabase.kt` — the Room database and migrations.
- `app/src/main/java/com/example/healthjournal/data/local/JournalEntry.kt` — the journal entry entity including the vitals columns.
- `app/src/main/java/com/example/healthjournal/data/local/WorkoutPreset.kt` — preset entity including optional warm-up columns.
- `app/src/main/java/com/example/healthjournal/data/local/WorkoutSession.kt` — session entity including warm-up snapshot/outcome columns.
- `app/src/main/java/com/example/healthjournal/data/JournalRepository.kt` — local persistence orchestration, including explicit-profile insert/tag overloads and the active-profile flow.
- `app/src/main/java/com/example/healthjournal/data/PersonalCardRepository.kt` — active-profile reads plus explicit-profile writes for an open editor.
- `app/src/main/java/com/example/healthjournal/data/BodyMeasurementRepository.kt` — active-profile and explicit-profile body measurement reads and writes.
- `app/src/main/java/com/example/healthjournal/data/GoalsRepository.kt` — profile-scoped body-measurement, `WORKOUT_WEEKLY_TARGET`, and daily Eat Diary nutrition/water goal persistence.
- `app/src/main/java/com/example/healthjournal/data/WorkoutRepository.kt` — per-profile workout session storage and single-active-session guard.
- `app/src/main/java/com/example/healthjournal/data/PresetRepository.kt` — per-profile preset storage with shared exercise catalog access.
- `app/src/main/java/com/example/healthjournal/data/local/FoodCatalogItem.kt` — canonical per-100g food catalog entity and tombstone fields.
- `app/src/main/java/com/example/healthjournal/data/local/MealLogEntry.kt` — profile-scoped meal snapshot and photo entity.
- `app/src/main/java/com/example/healthjournal/data/local/WaterLogEntry.kt` — profile-scoped hydration log entity.
- `app/src/main/java/com/example/healthjournal/data/local/FoodPortionMemory.kt` — per-profile last-used portion recall entity.
- `app/src/main/java/com/example/healthjournal/data/local/BuiltInFoodCatalog.kt` — EN/RU staple catalog and idempotent seeder.
- `app/src/main/java/com/example/healthjournal/data/remote/OpenFoodFactsClient.kt` — Open Food Facts v2 barcode/search HTTP client and macro normalizer.
- `app/src/main/java/com/example/healthjournal/data/EatDiaryRepository.kt` — Eat Diary catalog, barcode cache, portion memory, water, and consolidated `#Nutrition` journal sync.
- `app/src/main/java/com/example/healthjournal/data/ProfileRepository.kt` — active profile preference, CRUD, archive/restore, and deletion rules.

Back to [[overview]]
