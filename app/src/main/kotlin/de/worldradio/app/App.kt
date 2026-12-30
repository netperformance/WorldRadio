package de.worldradio.app

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

open class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var store: Store private set
    lateinit var radio: Radio private set
    val catalog = MutableStateFlow<Catalog?>(null)
    /** Die Senderliste ohne die eigenen Listen. [catalog] ist beides zusammen. */
    val base = MutableStateFlow<Catalog?>(null)
    val own = MutableStateFlow<List<OwnList>>(emptyList())
    val importing = MutableStateFlow(false)
    val imported = MutableStateFlow<ImportResult?>(null)
    private val ownFiles = Mutex()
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
        scope.launch(Dispatchers.IO) {
            take(Catalog.load(this@App)) // die eigenen Listen kommen gleich danach, so startet die App auch mit großen Listen schnell
            ownFiles.withLock { OwnLists.load(this@App).let { if (it.isNotEmpty()) show { own.value = it } } }
        }
        scope.launch {
            store.saved.map { it.updateEvery to it.updateWifiOnly }.distinctUntilChanged()
                .collect { (days, wifi) -> scheduleUpdates(days, wifi) }
        }
    }

    /** Übernimmt eine Senderliste. Gemerkte Sender bekommen dabei die neuen Angaben, etwa ein berichtigtes Land. */
    fun take(fresh: Catalog) = show { base.value = fresh }

    @Synchronized private fun show(change: () -> Unit) {
        change()
        val (all, counted) = OwnLists.merge(base.value ?: return, own.value)
        own.value = counted
        Spots.reset(all.stations)
        all.qualities
        store.refresh(all.byUrl)
        scope.launch { radio.refresh(all.byUrl) }
        catalog.value = all
    }

    /** Läuft weiter, auch wenn man die Einstellungen verlässt. */
    fun import(uri: Uri) {
        if (!importing.compareAndSet(false, true)) return
        imported.value = null
        scope.launch {
            imported.value = withContext(Dispatchers.IO) { ownFiles.withLock { read(uri) } }
            importing.value = false
        }
    }

    private fun read(uri: Uri): ImportResult = try {
        val old = own.value
        val new = OwnLists.store(this, uri, old)
        if (new == null) ImportResult.Empty else {
            val (list, skipped) = new
            show { own.value = old.filter { it.file != list.file } + list }
            val added = own.value.first { it.file == list.file }.added
            ImportResult.Done(added, list.stations.size - added, skipped, old.any { it.file == list.file })
        }
    } catch (e: OwnLists.TooBigException) { ImportResult.TooBig
    } catch (e: OutOfMemoryError) { ImportResult.TooBig
    } catch (e: IOException) { ImportResult.Unreadable
    } catch (e: SecurityException) { ImportResult.Unreadable }

    /** Entfernt eine eigene Liste. Was davon in einer Playlist steht, bleibt dort. */
    fun drop(list: OwnList) {
        imported.value = null
        scope.launch(Dispatchers.IO) { ownFiles.withLock { list.file.delete(); show { own.value = own.value.filter { it.file != list.file } } } }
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
