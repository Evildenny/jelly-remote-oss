# Contributing

Thanks for helping. Bug reports, translations and pull requests are all welcome.

## Before you start

- For anything bigger than a small fix, open an issue first so we can agree on the approach.
- Keep changes focused: one fix or feature per pull request.
- Run the tests (`./gradlew testJellyfinOssDebugUnitTest testEmbyOssDebugUnitTest`) and lint
  (`./gradlew lintJellyfinOssDebug lintEmbyOssDebug`) before you open the pull request.
- New user-facing text goes in `app/src/main/res/values/strings.xml`. Add the same string name to the
  other `values-*` folders too; an English placeholder is fine if you don't speak the language.

## Contributor agreement

Jelly Remote is published by DABJR LLC, which also sells a Google Play edition with extra paid
features. So that a contribution can go into both editions, contributors agree to the
[Contributor License Agreement](CLA.md) once. You keep the copyright in your work, and it's published
to everyone under the GPL like the rest of this repository.

When you open your first pull request, a bot comments with a sentence to reply with. Reply with it
and you're done: it covers all your future pull requests too. Pull requests can't be merged until
the agreement is signed.

## Code style

Kotlin's official style (`kotlin.code.style=official`), Compose for UI, Hilt for dependencies. Comments
explain why, not what. Every call to the server's SDK runs off the main thread (`Dispatchers.IO`).
