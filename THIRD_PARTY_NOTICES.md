# Third-party notices

Kelma Review is licensed under Apache License 2.0. Its build uses reviewed third-party dependencies,
including the following principal components. Distribution builds must retain
the complete license texts supplied by their dependency artifacts.

- **kelma-fsrs-v6** — Apache License 2.0. Its FSRS-7 scheduler is a port of
  open-spaced-repetition/fsrs-rs v7.0.0 (BSD-3-Clause, Copyright (c) 2023, Open
  Spaced Repetition); the full notice is in kelma-fsrs-v6's `THIRD_PARTY_NOTICES.md`.
- **Kotlin and kotlinx libraries** — Apache License 2.0.
- **Compose Multiplatform and AndroidX** — Apache License 2.0.
- **Ktor** — Apache License 2.0.
- **SQLDelight** — Apache License 2.0.
- **SQLite** — public domain.
- **OkHttp, Okio, Guava, Touchlab SQLiter/Stately, and kotlinx-io transitive runtime components** — Apache License 2.0.
- **Square Zstd-KMP** — Apache License 2.0; its bundled Zstandard native library is BSD-3-Clause.
- **SLF4J** — MIT License.
- **MathJax 3.2.2** (`tex-svg-full.js`, bundled to typeset maths on cards) — Apache License 2.0, Copyright
  (c) 2009–2022 The MathJax Consortium. It includes mhchemParser (Apache License 2.0, Copyright (c)
  2015–2021 Martin Hensel) and mj-context-menu (Apache License 2.0, The MathJax Consortium).
- **OpenJFX / JavaFX WebKit desktop runtime** — GNU General Public License 2.0 with the Classpath Exception.
- **Lexend** (`composeResources/font/lexend.ttf`, the Kelma scheme's headings) — SIL Open Font License 1.1,
  Copyright 2018 The Lexend Project Authors, with Reserved Font Name “RevReading Lexend”; bundled unmodified, the
  license text is `files/legal/OFL-Lexend.txt`.
- **Atkinson Hyperlegible Next** (`composeResources/font/atkinson_hyperlegible_next.ttf`, the Kelma scheme's text) —
  SIL Open Font License 1.1, Copyright 2020-2024 The Atkinson Hyperlegible Next Project Authors; bundled
  unmodified, the license text is `files/legal/OFL-AtkinsonHyperlegibleNext.txt`.
- **JUnit 4** (test only) — Eclipse Public License 1.0.

Development-only FSRS oracle packages and their provenance are documented by
`kelma-fsrs-v6`; Python, PyTorch, pandas, NumPy, and SciPy are not application
runtime dependencies.
