# Examples

Each `<name>.kt` demonstrates one or more [mutation operators](../../../../docs/mutations.md). The generated `<name>.mutants.txt` lists its mutants.

`ExamplesTest` checks the mutant list and verifies that the baseline reaches each mutant except those marked `[no effect: …]`. It also compiles each replacement without the plugin and compares its output with the active mutant's output when the replacement compiles. Run `./gradlew :compiler:check` to test with Kotlin 2.3, 2.4, and 2.5.

## Add or change an example

1. Write `<name>.kt` with a first line such as `// operators: elvis, safe-call`. Print the results from `main()`. Name the file after the operator when testing just one.
2. Run `./gradlew :compiler:updateExamples`.
3. Review every changed line of `<name>.mutants.txt`. The test cannot catch a bug shared by the replacement text and the active mutant.

Mutants can still evaluate expressions their replacement text leaves out, such as the condition in `if (next())`. Test these side effects separately.

## Skipped changes

`<name>.skipped.txt` lists changes an operator skips because later code depends on the original. `SkippedMutantsTest` embeds them and marks runnable ones `[could be kept: …]`. To track skipped changes for an example, create an empty `<name>.skipped.txt` and run `updateExamples`.

## Marks in the list

| Mark | Meaning |
| --- | --- |
| `[no effect: …]` | Output matches the original. Adjust inputs if possible. |
| `[not compared: …]` | The replacement does not compile. The mutant list and baseline checks still run. Check whether the example or replacement text caused the error. An exception unrelated to `!!` or an explicit cast indicates a smart cast that needs the original. The operator should skip that change. |
