---
name: bump-version
description: Bump the Exif Notes Android app to a requested semantic version and update its in-app release notes from Git commits since the previous release tag.
---

# Bump Exif Notes version

1. Take the requested version from the invocation, for example `$bump-version 1.25.0`. Ask for a version if one is missing. Read `versionName` and `versionCode` in `app/build.gradle.kts` before making any edits.
2. Validate the requested and current names as Semantic Versioning 2.0.0 versions. Compare major, minor, and patch numerically. For matching core versions, a release outranks a prerelease. Compare prerelease identifiers in order, numerically for two numeric identifiers and in ASCII order for two nonnumeric identifiers. Numeric identifiers rank below nonnumeric ones, and a shorter list ranks lower when all shared identifiers match. Ignore build metadata for precedence. If either version is invalid or the requested version has equal or lower precedence, report the problem and leave both files untouched.
3. Use `v<current versionName>` as the previous release tag, such as `v1.24.0` for `1.24.0`. Verify that the tag resolves to a commit in `HEAD` history, then read the commit subjects and bodies with `git log --format="%h %s%n%b" v<current versionName>..HEAD`, substituting the actual tag. If the tag is unavailable or outside that history, report the issue before editing.
   - Write very brief, user-facing bullets. Focus each bullet on what changed for the user. Combine duplicate descriptions from merge and individual commits, and group related fixes where helpful.
   - Order bullets from most to least consequential for users. With five or fewer bullets, use one list. With more than five, group the bullets under `New features` and `Bug fixes`, in that section order, and rank the bullets by impact within each section.
4. In `app/build.gradle.kts`, increase `versionCode` by exactly one and set `versionName` to the requested string.
5. In `app/src/main/res/values/strings.xml`, use literal Android escapes and follow the v1.24.0 entries for grouped notes.
   - In `VersionHistoryStatement`, prepend a heading in the form `<b>vVERSION YYYY-MM-DD:</b>` using the new version and current local date. Use `\n\u2022 ` before each bullet in a flat list. For grouped notes, put `\n\n` before each plain-text section heading and before its first bullet, then use `\n\u2022 ` before each subsequent bullet in that section. Separate the new entry from the preserved history with `\n\n`.
   - In `Updates`, keep `<b>Updates in this version:</b>` and replace the old notes with the same section headings and bullets in the same order. Use the same spacing as in the grouped history entry. For a flat list, use `\n\n` before the first bullet and `\n` before each subsequent bullet. Keep the trailing `\n`.
   - Write each bullet marker as `\u2022 ` and escape the release-note text for XML and Android string resources.
6. Review the diff and run `git diff --check`. Verify that the XML parses, the version code increased by one, and the new notes in both resources have identical section headings, bullet text, and order. Report the new version and version code, the tag used for the notes, and the checks run. Leave committing and tagging to a separate request.
