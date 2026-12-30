package de.worldradio.app

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

open class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var store: Store private set
    lateinit var radio: Radio private set
    val catalog = MutableStateFlow<Catalog?>(null)
    val map = MutableStateFlow<WorldMap?>(null)
    lateinit var visible: StateFlow<Visible> private set

    override fun onCreate() {
        super.onCreate()
        store = Store(this, scope)
        val filter = store.saved.map { it.qualities to it.hidden }.distinctUntilChanged()
        visible = combine(catalog, filter) { c, (q, h) ->
            if (c == null) Visible.EMPTY else Visible.of(c, q, h.mapTo(HashSet()) { it.url })
        }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, Visible.EMPTY)
        radio = Radio(this, store, visible, scope)
        scope.launch(Dispatchers.IO) { map.value = WorldMap.load(this@App) }
        scope.launch(Dispatchers.IO) { take(Catalog.load(this@App)) }
        scope.launch {
            store.saved.map { it.updateEvery to it.updateWifiOnly }.distinctUntilChanged()
                .collect { (days, wifi) -> scheduleUpdates(days, wifi) }
        }
    }

    /** Übernimmt eine Senderliste. Gemerkte Sender bekommen dabei die neuen Angaben, etwa ein berichtigtes Land. */
    fun take(fresh: Catalog) {
        Spots.reset(fresh.stations)
        store.refresh(fresh.byUrl)
        scope.launch { radio.refresh(fresh.byUrl) }
        catalog.value = fresh
    }

    protected open fun scheduleUpdates(days: Int, wifiOnly: Boolean) = UpdateWorker.schedule(this, days, wifiOnly)

    /** Text in der in der App gewählten Sprache, für Benachrichtigungen und Sperrbildschirm. */
    fun text(id: Int, vararg args: Any): String = localized(this, store.now.language).getString(id, *args)
}

val Context.app get() = applicationContext as App

fun localeConfig(base: Configuration, language: String) = Configuration(base).apply {
    if (language.isNotEmpty()) setLocales(LocaleList(Locale.forLanguageTag(language)))
}

fun localized(context: Context, language: String): Context =
    if (language.isEmpty()) context
    else context.createConfigurationContext(localeConfig(context.resources.configuration, language))
