package dev.pexlechris.panigiria

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.pexlechris.panigiria.data.Api
import dev.pexlechris.panigiria.data.EventRepository
import dev.pexlechris.panigiria.data.Settings
import dev.pexlechris.panigiria.queue.QueueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json

/** Simple service locator: the app is small enough that a DI framework is not needed. */
object Graph {
    lateinit var app: Application
        private set
    lateinit var settings: Settings
        private set
    lateinit var api: Api
        private set
    lateinit var events: EventRepository
        private set
    lateinit var queue: QueueStore
        private set

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun init(app: Application) {
        this.app = app
        settings = Settings(app)
        api = Api(settings)
        events = EventRepository(app, api, settings)
        queue = QueueStore(app)
    }
}

class App : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }

    // Images go through the same OkHttp client, which adds the token header for our server.
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Graph.api.client })) }
            .crossfade(true)
            .build()
}
