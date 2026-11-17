# Carnet Santé Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans. Track steps below.

**Goal:** Implement the approved offline family health journal as a buildable Android application.

**Architecture:** Pure Kotlin core for FHIR, profile invariants, authenticated archives and synchronization decisions; Android adapters for SQLCipher, Keystore, documents and Health Connect; Compose UI.

**Tech Stack:** Kotlin 2.1.20, AGP 8.10.1, Compose, Room, SQLCipher, kotlinx.serialization, Bouncy Castle, Health Connect 1.1.0.

**Spec:** ../specs/2026-11-17-carnet-sante-design.md

## Global Constraints
- minSdk 31; offline; French UI; common authenticated vault; no cloud or analytics.
- No cross-profile references/exports/publication; no silent clinical merges.
- Encryption and explicit export; restore never mutates existing data before validation.

## Review Focus
- Multipatient FHIR and references to another patient must not leak across profiles.
- Malformed, oversized archives and wrong passwords must leave the old vault intact.
- Permissions/activity transitions must not expose a formerly unlocked screen or key.
- HC token expiry and retries must not replay writes or double count sources.
- Process interruption during document operations must preserve a usable encrypted vault.

## Tasks
1. Core (`core/.../Model.kt`, `Fhir.kt`, `Crypto.kt`, `Archive.kt`, `SyncPolicy.kt`): write behavioral tests for profile isolation, imports, export roundtrip, archive tampering and sync ownership; run red, implement, run `:core:test` green.
2. Storage (`app/.../storage`): implement Room rows and transactional Snapshot repository, authenticated Keystore wrapping and encrypted documents; add instrumented encrypted roundtrip/profile tests; compile adapter.
3. Health (`app/.../health`): implement type mapping and permission-aware read/write/change reconciliation, selected profile association and aggregates; test pure decisions in core and compile real SDK adapter.
4. UI (`app/.../ui`, MainActivity): unlock, profile CRUD, entry/document CRUD, dossiers, timeline/filters/charts, import preview, exports/restore and HC settings. Tests exercise profile switching and manual record workflow.
5. Delivery: run core/Android unit tests, lint and assemble; perform fresh review, fix important findings; document device-only validation, release signing and APK checksum.

## Verification commands
`./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`

`./gradlew :app:connectedDebugAndroidTest` when an Android device/emulator is available.
