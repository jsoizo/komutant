# Examples

Each `<name>.kt` demonstrates one or more [mutation operators](../../../../docs/mutations.md); `<name>.mutants.txt` lists its generated mutants.

`ExamplesTest` substitutes each mutant's replacement text into the source, compiles without the plugin, checks identical output, compares against `<name>.mutants.txt`, and verifies the baseline reaches every mutant except those marked `[no effect: …]`. Run `./gradlew :compiler:check` to test with Kotlin 2.3, 2.4, and 2.5.

## Add or change an example

1. Write `<name>.kt` with operators named on line 1 (e.g. `// operators: elvis, safe-call`) and `main()` printing results. Name the file after the operator when testing just one.
2. Run `./gradlew :compiler:updateExamples`.
3. Review every changed line of `<name>.mutants.txt`. Comparison cannot catch an operator wrong in both text and behavior (e.g. `a + b` → `a * b`).

Avoid side effects in expressions left out by a replacement (e.g. `if (next())`); test those separately, because mutants can still evaluate them.

## Skipped changes

`<name>.skipped.txt` lists changes an operator skips because later code needs the original (e.g. a smart cast). `SkippedMutantsTest` embeds them anyway and marks runnable ones `[could be kept: …]`. To track skipped changes for an example, create an empty `<name>.skipped.txt` and run `updateExamples`.

## Marks in the list

| Mark | Meaning |
| --- | --- |
| `[no effect: …]` | Output matches the original; adjust inputs if possible. |
| `[not compared: …]` | Replacement does not compile, so output comparison is skipped (list and baseline reachability are still checked). Confirm the cause is the example, not broken replacement text. An exception not from `!!` or a cast in the example means a smart cast needs the original and the operator should skip the change. |
