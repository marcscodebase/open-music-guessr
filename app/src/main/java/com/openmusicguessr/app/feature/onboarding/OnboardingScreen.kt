package com.openmusicguessr.app.feature.onboarding

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    onConfigureSource: (String) -> Unit,
) {
    PlaceholderScreen(titleRes = R.string.onboarding_language_title, onBack = onFinished)
}
