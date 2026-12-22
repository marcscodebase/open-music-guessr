package com.openmusicguessr.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.AppLanguage
import com.openmusicguessr.app.ui.navigation.AppNavGraph
import com.openmusicguessr.app.ui.theme.OpenMusicGuessrTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var userPreferencesStore: UserPreferencesStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyStoredLanguage()
        setContent {
            OpenMusicGuessrTheme {
                AppNavGraph()
            }
        }
    }

    private fun applyStoredLanguage() {
        lifecycleScope.launch {
            val language = userPreferencesStore.current().appLanguage
            val target = LocaleListCompat.forLanguageTags(language.tag ?: AppLanguage.SYSTEM.tag ?: "")
            val current = AppCompatDelegate.getApplicationLocales()
            if (language == AppLanguage.SYSTEM) {
                if (!current.isEmpty) {
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
                }
            } else if (current.toLanguageTags() != target.toLanguageTags()) {
                AppCompatDelegate.setApplicationLocales(target)
            }
        }
    }
}
