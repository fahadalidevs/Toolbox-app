package com.example.toolbox

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Hilt entry point. Nothing else lives here: the job queue, engines and repositories are all
 * constructor-injected singletons.
 */
@HiltAndroidApp
class ToolboxApp : Application()
