---
name: bump-version
description: Bump the Exif Notes Android app to a requested semantic version and update its in-app release notes from Git commits since the previous release tag.
---

# Bump Exif Notes version

1. Take the requested version from the invocation, for example `$bump-version 1.24.0`. Ask for a version if one is missing. Read `versionName` and `versionCode` in `app/build.gradle.kts` before making any edits.
2. Validate the requested and current names as Semantic Versioning 2.0.0 versions. Compare major, minor, and patch numerically. For matching core versions, a release outranks a prerelease. Compare prerelease identifiers in order, numerically for two numeric identifiers and in ASCII order for two nonnumeric identifiers. Numeric identifiers rank below nonnumeric ones, and a shorter list ranks lower when all shared identifiers match. Ignore build metadata for precedence. If either version is invalid or the requested version has equal or lower precedence, report the problem and leave both files untouched.
3. Use `v<current versionName>` as the previous release tag, such as `v1.23.0` for `1.23.0`. Verify that the tag resolves to a commit in `HEAD` history, then read the commit subjects and bodies with `git log --format="%h %s%n%b" v<current versionName>..HEAD`, substituting the actual tag. If the tag is unavailable or outside that history, report the issue before editing. Write brief, user-facing bullets about the changes. Combine duplicate descriptions from merge and individual commits, and group related fixes where helpful.
4. In `app/build.gradle.kts`, increase `versionCode` by exactly one and set `versionName` to the requested string.
5. In `app/src/main/res/values/strings.xml`, prepend the new entry to `VersionHistoryStatement`. Use the heading `v<new version> YYYY-MM-DD:` with the current local date, followed by one `\n-` line per bullet. Put the literal `\n\n` before the previous heading and preserve the existing history. In `Updates`, keep the `Updates in this version:` heading, replace the previous bullets with the same new bullet text in the same order, and keep the existing blank line before the first bullet and trailing `\n`. Escape release-note text for XML and Android string resources.
6. Review the diff and run `git diff --check`. Verify that the XML parses, the version code increased by one, and the two resources have identical new bullets. Report the new version and version code, the tag used for the notes, and the checks run. Leave committing and tagging to a separate request.
