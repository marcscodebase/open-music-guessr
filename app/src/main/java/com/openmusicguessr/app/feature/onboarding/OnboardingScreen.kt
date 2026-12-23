package com.openmusicguessr.app.feature.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.model.AppLanguage

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    onConfigureSource: (String) -> Unit,
    onOpenWireGuard: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold { padding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.onboarding_progress,
                        state.step,
                        OnboardingViewModel.TOTAL_STEPS,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondary,
                )

                when (state.step) {
                    1 -> LanguageStep(onSelect = viewModel::selectLanguage)
                    2 -> SourceStep(
                        onConfigure = { sourceId ->
                            viewModel.selectSource(sourceId)
                            onConfigureSource(sourceId)
                        },
                        onOpenWireGuard = onOpenWireGuard,
                        onSkip = viewModel::next,
                    )

                    else -> TutorialStep(
                        onStart = { viewModel.complete(onFinished) },
                    )
                }

                if (state.step > 1) {
                    TextButton(onClick = viewModel::back) {
                        Text(stringResource(R.string.action_back))
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageStep(onSelect: (AppLanguage) -> Unit) {
    Text(
        text = stringResource(R.string.onboarding_language_title),
        style = MaterialTheme.typography.displayMedium,
        textAlign = TextAlign.Center,
    )
    Text(
        text = stringResource(R.string.onboarding_language_subtitle),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    LanguageCard(label = stringResource(R.string.language_de), onClick = { onSelect(AppLanguage.GERMAN) })
    LanguageCard(label = stringResource(R.string.language_en), onClick = { onSelect(AppLanguage.ENGLISH) })
}

@Composable
private fun LanguageCard(label: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = label, style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
private fun SourceStep(
    onConfigure: (String) -> Unit,
    onOpenWireGuard: () -> Unit,
    onSkip: () -> Unit,
) {
    Text(
        text = stringResource(R.string.onboarding_source_title),
        style = MaterialTheme.typography.displayMedium,
        textAlign = TextAlign.Center,
    )
    Text(
        text = stringResource(R.string.onboarding_source_subtitle),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    SourceCard(
        name = stringResource(R.string.source_jellyfin),
        onClick = { onConfigure("jellyfin") },
    )
    SourceCard(
        name = stringResource(R.string.source_navidrome),
        onClick = { onConfigure("navidrome") },
    )
    SourceCard(
        name = stringResource(R.string.source_local),
        onClick = { onConfigure("local") },
    )
    OutlinedButton(
        onClick = onOpenWireGuard,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        Text(stringResource(R.string.wireguard_title))
    }
    OutlinedButton(
        onClick = onSkip,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        Text(stringResource(R.string.onboarding_skip_later))
    }
}

@Composable
private fun SourceCard(name: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = name, style = MaterialTheme.typography.titleLarge)
            Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onboarding_configure_now))
            }
        }
    }
}

@Composable
private fun TutorialStep(onStart: () -> Unit) {
    Text(
        text = stringResource(R.string.onboarding_tutorial_title),
        style = MaterialTheme.typography.displayMedium,
        textAlign = TextAlign.Center,
    )
    TutorialEntry(number = 1, text = stringResource(R.string.onboarding_tutorial_step1))
    TutorialEntry(number = 2, text = stringResource(R.string.onboarding_tutorial_step2))
    TutorialEntry(number = 3, text = stringResource(R.string.onboarding_tutorial_step3))
    Card(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.onboarding_tutorial_watch_warning),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
    Button(
        onClick = onStart,
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp),
    ) {
        Text(stringResource(R.string.onboarding_start_playing))
    }
}

@Composable
private fun TutorialEntry(number: Int, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .then(Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            ) {}
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
    }
}
