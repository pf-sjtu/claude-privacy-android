# Contributing

Use a synthetic fixture and a test account you control. Include the affected Android, Claude and Xposed versions, the observed behavior, and the exact reproduction steps. Send only fixed event names or redacted screenshots to public issues. Avoid sharing prompts, authorization headers, device identifiers, or whole logcat captures.

For patches, describe the observed boundary, keep new interception scoped to the Claude main process, and add a focused regression case when a behavior changes. Run the [portable build](docs/BUILD.md) before submitting. For runtime changes, include paired positive and negative synthetic scenarios. A clean build does not establish phone compatibility or the completeness of privacy coverage.

Please open an issue for feature ideas, false positives, and compatibility reports. For an issue that could expose personal information through this project, contact the maintainer via a GitHub private vulnerability report if available before sharing reproduction details publicly.
