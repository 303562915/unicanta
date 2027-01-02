package io.github.samolego.canta.core

private val apkPartialSuffix = Regex("""(?:\.s(?:[0-9]+|[0-9a-f]{64}))?\.(?:part|seg[0-9]+)""")

/** Matches one APK's direct, legacy numbered-source and SHA-256-source partial files. */
internal fun isApkDownloadPartialFile(fileName: String, candidateName: String): Boolean =
    candidateName.startsWith(fileName) &&
        apkPartialSuffix.matches(candidateName.removePrefix(fileName))
