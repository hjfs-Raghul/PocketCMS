package com.pocketcms.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** A button that lets the user pick images and reports their site paths. */
typealias ImageSelector = @Composable (label: String, multiple: Boolean, onPicked: (List<String>) -> Unit) -> Unit

val LocalImageSelector = staticCompositionLocalOf<ImageSelector?> { null }
