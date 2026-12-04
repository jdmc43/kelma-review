package tech.kelma.app

import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.precomposedStringWithCanonicalMapping

internal actual fun normalizeNfc(text: String): String =
    NSString.create(string = text).precomposedStringWithCanonicalMapping

internal actual fun normalizeNfd(text: String): String =
    NSString.create(string = text).decomposedStringWithCanonicalMapping
