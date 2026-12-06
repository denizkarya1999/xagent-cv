package com.deniz.xagentcv

import android.app.Application

/**
 * Application class. Models are owned by [MainViewModel]: loaded once, released when it is cleared.
 * `MainActivity` is `singleTask`, so there is only ever one activity, one view model and one copy
 * of the models, whatever intent starts the app.
 */
class XAgentApp : Application()
