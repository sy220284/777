package com.labteto.dshmobile.local

import android.content.Context
import android.os.Build
import org.junit.Assert.assertEquals

/** Match the install cache key to the full signed package; CLI output has no Debian revision. */
internal fun Context.assertBundledUpstreamVersion(runtime: String): String {
    val abi = Build.SUPPORTED_ABIS.first { it == "x86_64" || it == "arm64-v8a" }
    val installKey = assets.open("runtime/$runtime/$runtime-version.txt").bufferedReader().use {
        it.readText().trim()
    }
    val packageVersion = assets.open("runtime/$runtime/$abi/packages.tsv").bufferedReader().useLines { lines ->
        lines.single { it.startsWith("$runtime\t") }.split('\t')[1]
    }
    assertEquals("Install key must include the package revision", packageVersion, installKey)
    val version = requireNotNull(Regex("""(\d+\.\d+\.\d+)(?:-\d+)?""").matchEntire(packageVersion)) {
        "Unexpected $runtime package version: $packageVersion"
    }
    return version.groupValues[1]
}
