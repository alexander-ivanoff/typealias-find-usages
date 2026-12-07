# Typealias Find Usages

An Android Studio / IntelliJ IDEA plugin that extends **Find Usages** (Alt+F7) for Kotlin classes, Java classes and Kotlin typealiases.

## What it does

When you run Find Usages on a class, the results include the class itself and every typealias in the project that refers to it:

| Case | Example |
|---|---|
| Direct | `typealias A = Target` |
| Transitive | `typealias B = A` |
| Inside generic arguments | `typealias L = List<Target>` |
| Through an import alias | `import x.Target as T` + `typealias A = T` |

Each typealias is shown as a secondary search target, so its own usages appear in the results too.

When you run Find Usages on a typealias that is a pure rename of a class (`A = Target`, `A = Target?`, `W<T> = Box<T>`, or a chain of those), the search starts from the root class. Typealiases with concrete type arguments (`List<Map<String, Any?>>`), star projections or function types keep the standard Find Usages behaviour.

The target class can come from the project, the SDK or a library. Typealiases are searched in the project scope. Highlighting of usages in the current file is unchanged.

## Compatibility

- Android Studio Meerkat (2024.3.1, build 243) and newer, IntelliJ IDEA 2024.3 and newer
- Kotlin plugin in K1 and K2 mode
- Requires the bundled Kotlin and Java plugins

## Install

1. Download `typealias-find-usages-<version>.zip` from [Releases](../../releases).
2. Open **Settings → Plugins → ⚙ → Install Plugin from Disk…** and select the zip.
3. Restart the IDE.

## Build

Requirements: JDK 21 or newer and a local Android Studio or IntelliJ IDEA installation to compile against.

Set the IDE path in `gradle.properties` (default: `/Applications/Android Studio.app`):

```properties
localIdePath=/Applications/Android Studio.app
```

Then build:

```bash
./gradlew buildPlugin
```

The plugin archive is written to `build/distributions/`.

## Publish

The first version is uploaded manually at [plugins.jetbrains.com](https://plugins.jetbrains.com). Later versions are published from Gradle with a token from **My Tokens** in the Marketplace profile:

```bash
PUBLISH_TOKEN=<token> ./gradlew publishPlugin
```

Release notes shown on the Marketplace page come from `CHANGELOG.html`.

## Verify compatibility

`verifyPlugin` runs the IntelliJ Plugin Verifier against the Android Studio versions in `verifyAndroidStudioVersions` and the local IDE from `localIdePath`. Each downloaded IDE takes about 3 GB of disk space.

```bash
./gradlew verifyPlugin
./gradlew verifyPlugin -PverifyAndroidStudioVersions=   # local IDE only
```

## How it works

- `TypeAliasAwareFindUsagesHandlerFactory` is registered first among Find Usages handler factories. It returns `null` for highlight requests and wraps the standard Kotlin or Java handler otherwise.
- Candidates come from `KotlinTypeAliasByExpansionShortNameIndex`, from `ReferencesSearch` on the class and on already found typealiases, and from typealiases in files that import the class under an alias.
- Every candidate is checked with the Kotlin Analysis API: its fully expanded type must mention the target class.

## License

[MIT](LICENSE)
