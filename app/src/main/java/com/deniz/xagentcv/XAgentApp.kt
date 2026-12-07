package com.deniz.xagentcv

import android.app.Application
import com.deniz.xagentcv.ml.ModelManager

/**
 * Application class. It owns the one [ModelManager] of the app, so there is only ever one copy of
 * the models in memory.
 *
 * `MainActivity` is `singleTask`, but Android can still create a second `MainActivity` (and with
 * it a second view model) before the first one is destroyed, for example when it restarts the app
 * after an update. Both view models then share this manager and the models are loaded once.
 */
class XAgentApp : Application() {
    val modelManager: ModelManager by lazy { ModelManager(this) }
}
