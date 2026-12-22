package com.openmusicguessr.app

import android.app.Application
import com.openmusicguessr.app.core.common.ApplicationScope
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class OpenMusicGuessrApp : Application() {

    @Inject
    lateinit var datasetRepository: HitsterDatasetRepository

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            runCatching { datasetRepository.ensureBundledImported() }
        }
    }
}
