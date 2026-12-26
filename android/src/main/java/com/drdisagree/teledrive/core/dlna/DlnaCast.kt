package com.drdisagree.teledrive.core.dlna

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.drdisagree.teledrive.core.music.CastKeepAliveService
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Uma TV da lista. [saved]: adicionada pelo IP; [online]: respondeu (null = ainda a verificar). */
data class DlnaEntry(val device: DlnaDevice, val saved: Boolean, val online: Boolean?)

enum class DlnaAddResult { OK, BAD_IP, BAD_URL, SILENT, NOT_A_TV }

/** O vídeo que está numa TV DLNA. */
class DlnaNow(val device: DlnaDevice, val fileId: String, val title: String, val player: DlnaPlayer, val subtitleId: String? = null)

/** As TVs DLNA encontradas e a que está em uso. Vive fora dos ecrãs: fechar o leitor não pára a TV. */
object DlnaCast {
    private const val TAG = "TeldraDlna"
    private const val PREFS = "teldra_dlna"
    private const val KEY = "tvs"
    private const val SEARCH_MS = 4000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _devices = MutableStateFlow<List<DlnaEntry>>(emptyList())
    val devices: StateFlow<List<DlnaEntry>> = _devices.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    /** TV escolhida (null = nenhuma). */
    private val _selected = MutableStateFlow<DlnaDevice?>(null)
    val selected: StateFlow<DlnaDevice?> = _selected.asStateFlow()

    private val _now = MutableStateFlow<DlnaNow?>(null)
    val now: StateFlow<DlnaNow?> = _now.asStateFlow()

    /** A última transmissão acabou porque o utilizador a parou (e não por fim ou erro). */
    @Volatile var stoppedByUser = false
        private set

    /** Como acabou a última transmissão. */
    @Volatile var lastStatus: DlnaStatus? = null
        private set

    private var client: DlnaClient? = null
    private var searchJob: Job? = null
    private var watch: Job? = null

    /** Mostra logo o que já se sabe e procura sempre: uma TV ligada entretanto aparece sozinha. */
    @Synchronized
    fun search(context: Context) {
        if (searchJob?.isActive == true) return
        val app = context.applicationContext
        _searching.value = true
        for (tv in savedTvs(app)) _devices.update { merge(it, DlnaEntry(tv, saved = true, online = null)) }
        searchJob = scope.launch {
            @Suppress("DEPRECATION")
            val lock = app.getSystemService(WifiManager::class.java)?.createMulticastLock("teldra:dlna")?.apply { setReferenceCounted(false) }
            try {
                runCatching { lock?.acquire() }
                val seen = java.util.Collections.synchronizedSet(HashSet<String>())
                val jobs = Dlna.lanInterfaces().map { (ni, address) ->
                    launch {
                        try {
                            Dlna.search(ni, address, SEARCH_MS) { location ->
                                if (seen.add(location)) launch { read(location) }
                            }
                        } catch (e: IOException) { Log.w(TAG, "procura em ${ni.name} falhou: ${e.message}") }
                    }
                } + savedTvs(app).map { tv -> launch { check(tv) } }
                jobs.joinAll()
            } finally {
                runCatching { lock?.release() }
                _searching.value = false
            }
        }
    }

    private fun read(location: String) {
        try {
            val d = Dlna.describe(location)
            if (d == null) Log.i(TAG, "$location respondeu, mas não reproduz vídeo") else {
                Log.i(TAG, "encontrada: ${d.name} em $location")
                _devices.update { merge(it, DlnaEntry(d, saved = it.any { e -> e.saved && e.device.udn == d.udn }, online = true)) }
            }
        } catch (e: IOException) { Log.w(TAG, "$location não deu a descrição: ${e.message}") }
    }

    private fun check(tv: DlnaDevice) {
        val fresh = try { Dlna.describe(tv.location) } catch (e: IOException) { Log.i(TAG, "${tv.name} não respondeu: ${e.message}"); null }
        val online = fresh != null && fresh.udn == tv.udn
        _devices.update { list ->
            // A procura pode já a ter encontrado noutro endereço (o IP mudou).
            if (!online && list.any { it.device.udn == tv.udn && it.online == true }) list
            else merge(list, DlnaEntry(if (online) fresh!! else tv, saved = true, online = online))
        }
    }

    /** Junta pelo UDN: a mesma TV nunca aparece duas vezes. */
    internal fun merge(list: List<DlnaEntry>, e: DlnaEntry): List<DlnaEntry> {
        val old = list.firstOrNull { it.device.udn == e.device.udn }
        val next = if (old == null) e else e.copy(saved = e.saved || old.saved)
        return (list.filter { it.device.udn != e.device.udn } + next).sortedBy { it.device.name.lowercase() }
    }

    /** «Adicionar TV pelo IP»: a Samsung está sempre em /dmr; outras marcas dão o endereço completo. */
    suspend fun add(context: Context, ip: String, url: String): DlnaAddResult = withContext(Dispatchers.IO) {
        val address = ip.trim()
        if (!Dlna.isPrivateIpv4(address)) return@withContext DlnaAddResult.BAD_IP
        val location = url.trim().ifEmpty { "http://$address:${Dlna.SAMSUNG_PORT}/dmr" }
        if (!Dlna.validLocation(address, location)) return@withContext DlnaAddResult.BAD_URL
        val d = try { Dlna.describe(location) } catch (e: IOException) {
            Log.i(TAG, "$location: ${e.message}")
            return@withContext DlnaAddResult.SILENT
        } ?: return@withContext DlnaAddResult.NOT_A_TV
        save(context, savedTvs(context).filter { it.udn != d.udn } + d)
        _devices.update { merge(it, DlnaEntry(d, saved = true, online = true)) }
        DlnaAddResult.OK
    }

    fun remove(context: Context, udn: String) {
        save(context, savedTvs(context).filter { it.udn != udn })
        _devices.update { list -> list.filter { it.device.udn != udn } }
    }

    // Uma TV por linha, campos separados por tabulação (nenhum deles os pode ter).
    private fun save(context: Context, tvs: List<DlnaDevice>) {
        val text = tvs.joinToString("\n") { d ->
            listOf(d.udn, d.name, d.ip, d.location, d.avTransport, d.avType, d.rendering, d.renderingType, d.connection, d.connectionType)
                .joinToString("\t") { it.orEmpty().replace(Regex("[\t\r\n]"), " ") }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, text).apply()
    }

    private fun savedTvs(context: Context): List<DlnaDevice> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty().lines().mapNotNull { l ->
            val f = l.split('\t')
            if (f.size != 10) null
            else DlnaDevice(f[0], f[1], f[2], f[3], f[4], f[5], f[6].ifEmpty { null }, f[7].ifEmpty { null }, f[8].ifEmpty { null }, f[9].ifEmpty { null })
        }

    fun select(device: DlnaDevice) {
        client = DlnaClient(device)
        stoppedByUser = false
        _selected.value = device
    }

    /** O nome que esta TV dá ao formato (a Samsung só aceita o .mkv como video/x-mkv). */
    suspend fun mimeFor(mime: String): String = withContext(Dispatchers.IO) { Dlna.mimeFor(mime, client?.acceptedMimes().orEmpty()) }

    /** Manda um vídeo para a TV escolhida (o mesmo vídeo com outra legenda recomeça em [startMs]). */
    @Synchronized
    fun load(context: Context, fileId: String, item: DlnaItem, startMs: Long, subtitleId: String? = null): DlnaNow? {
        val c = client ?: return null
        val app = context.applicationContext
        val player = _now.value?.player ?: DlnaPlayer(c, scope)
        val current = DlnaNow(c.device, fileId, item.title, player, subtitleId)
        watch?.cancel()
        player.load(item, startMs)
        _now.value = current
        CastKeepAliveService.start(app, c.device.name)
        watch = scope.launch {
            player.status.collect { s ->
                if (s.state == DlnaState.ENDED || s.state == DlnaState.FAILED) {
                    Log.i(TAG, "${c.device.name}: ${s.state} ${s.error.orEmpty()}")
                    release(app, byUser = false)
                }
            }
        }
        return current
    }

    /** O Stop: pára a TV e larga-a. */
    fun stop(context: Context) {
        if (_selected.value == null) return
        _now.value?.player?.stop()
        release(context.applicationContext, byUser = true)
    }

    @Synchronized
    private fun release(app: Context, byUser: Boolean) {
        stoppedByUser = byUser
        lastStatus = _now.value?.player?.status?.value
        _now.value = null
        _selected.value = null
        client = null
        CastKeepAliveService.stop(app)
        watch?.cancel()
    }
}
