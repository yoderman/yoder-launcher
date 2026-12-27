package io.github.yoderman.yoderlauncher

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.math.max

private const val TAG = "YoderMaps"
private const val INSTALLED = "installed.json"
private const val SPARE_BYTES = 100_000_000L
private const val SHADE_BELOW = "waterway_tunnel" // The style's first layer above the land cover.

/** One file of a release of yoder-maps: map or terrain for an area, at the zoom levels [minzoom] and up. */
class Pack(
    val id: String,
    /** Elevation tiles for hill shading rather than map. */
    val terrain: Boolean,
    /** A table of roads and their limits, which isn't drawn. */
    val speed: Boolean,
    val file: String,
    val minzoom: Int,
    /** West, south, east, north; null for the whole world. */
    val bounds: List<Double>?,
    val size: Long,
    val sha256: String,
    val url: String,
    private val json: JSONObject,
) {
    fun toJson() = json
}

/** The map and terrain packs of one release, as its catalog.json lists them. */
class MapCatalog(val version: Long, val packs: List<Pack>) {
    fun toJson() = JSONObject().put("format", 1).put("packs", JSONArray(packs.map { it.toJson() }))

    companion object {
        fun parse(text: String): MapCatalog {
            val json = JSONObject(text)
            require(json.getInt("format") == 1) { "Unknown catalog format" }
            val listed = json.getJSONArray("packs")
            val packs = (0 until listed.length()).map(listed::getJSONObject)
                .filter { it.getString("kind") in setOf("map", "terrain", "speed") }
                .map { pack ->
                    val bbox = pack.optString("bbox")
                    Pack(
                        // The id and file become file names here, so nothing that could leave the folder.
                        pack.getString("id").also { require(it.matches(Regex("[a-z0-9-]+"))) },
                        pack.getString("kind") == "terrain",
                        pack.getString("kind") == "speed",
                        pack.getString("file").also { require(it.matches(Regex("[a-z0-9-]+\\.(pmtiles|bin)"))) },
                        pack.getInt("minzoom"),
                        if (bbox.isEmpty()) null else bbox.split(",").map(String::toDouble),
                        pack.getLong("size"),
                        pack.getString("sha256"),
                        pack.getString("url"),
                        pack,
                    )
                }
            require(packs.isNotEmpty())
            // The release is tagged maps-<number>, which its download addresses carry.
            val version = Regex("/maps-(\\d+)/").find(packs.first().url)!!.groupValues[1].toLong()
            return MapCatalog(version, packs)
        }
    }
}

/** The maps downloaded to this device. */
object MapStore {
    private fun folder(context: Context) = File(context.filesDir, "maps").apply { mkdirs() }

    /** Named after its contents, so a new version never overwrites one the map is reading. */
    fun fileFor(context: Context, pack: Pack) = File(folder(context), "${pack.id}-${pack.sha256.take(12)}.${pack.file.substringAfterLast('.')}")

    fun has(context: Context, pack: Pack) = fileFor(context, pack).length() == pack.size

    fun installed(context: Context): MapCatalog? = runCatching {
        MapCatalog.parse(File(folder(context), INSTALLED).readText()).takeIf { maps -> maps.packs.all { has(context, it) } }
    }.getOrNull()

    fun save(context: Context, catalog: MapCatalog) {
        val partial = File(folder(context), "$INSTALLED.part")
        partial.writeText(catalog.toJson().toString())
        if (!partial.renameTo(File(folder(context), INSTALLED))) throw IOException("Could not save the map list")
    }

    /** What unfinished and replaced downloads have left behind: nothing the installed list names. */
    fun leftovers(context: Context): List<File> {
        val listed = runCatching {
            MapCatalog.parse(File(folder(context), INSTALLED).readText()).packs.map { fileFor(context, it).name }
        }.getOrDefault(emptyList())
        val maps = folder(context).listFiles().orEmpty()
            .filter { it.name.endsWith(".part") || isPack(it) && it.name !in listed }
        return maps + listOfNotNull(File(context.cacheDir, APK_NAME).takeIf { it.exists() })
    }

    /** Removes maps that have been replaced. Only safe before the map has opened any. */
    fun cleanUp(context: Context) {
        val keep = installed(context)?.packs?.map { fileFor(context, it).name } ?: return
        folder(context).listFiles()?.filter { isPack(it) && it.name !in keep }?.forEach { it.delete() }
    }

    private fun isPack(file: File) = file.name.endsWith(".pmtiles") || file.name.endsWith(".bin")

    /**
     * The bundled style, drawn once for each pack: the wide, coarse ones first. Over its own area each
     * finer pack first paints out what is underneath, so that nothing shows twice. A map pack with a
     * terrain pack of the same area gets hill shading, over the land and under water and roads.
     */
    fun style(context: Context, base: String, maps: MapCatalog): String {
        val style = JSONObject(base)
        val layers = style.getJSONArray("layers").let { array -> (0 until array.length()).map(array::getJSONObject) }
        val background = layers.first { it.getString("type") == "background" }
        val color = background.getJSONObject("paint").get("background-color")
        val sources = JSONObject()
        val drawn = JSONArray().put(background)
        val terrain = maps.packs.filter { it.terrain }.associateBy { it.id }
        maps.packs.filterNot { it.terrain || it.speed }.sortedBy { it.minzoom }.forEachIndexed { index, pack ->
            sources.put(
                pack.id,
                JSONObject().put("type", "vector").put("url", "pmtiles://file://${fileFor(context, pack).absolutePath}"),
            )
            if (index > 0 && pack.bounds != null) {
                sources.put("${pack.id}-area", area(pack.bounds))
                drawn.put(
                    JSONObject().put("id", "cover@${pack.id}").put("type", "fill").put("source", "${pack.id}-area")
                        .put("minzoom", pack.minzoom)
                        .put("paint", JSONObject().put("fill-color", color)),
                )
            }
            for (layer in layers) {
                if (layer === background) continue
                val relief = terrain["${pack.id}-terrain"]
                if (relief != null && layer.getString("id") == SHADE_BELOW) {
                    sources.put(relief.id, elevation(context, relief))
                    drawn.put(shading(relief, pack.minzoom))
                }
                val from = max(layer.optDouble("minzoom", 0.0), if (index == 0) 0.0 else pack.minzoom.toDouble())
                if (layer.has("maxzoom") && layer.getDouble("maxzoom") <= from) continue
                val copy = JSONObject(layer.toString())
                    .put("id", "${layer.getString("id")}@${pack.id}")
                    .put("source", pack.id)
                if (from > 0) copy.put("minzoom", from)
                drawn.put(copy)
            }
        }
        return style.put("sources", sources).put("layers", drawn).toString()
    }

    private fun elevation(context: Context, pack: Pack) = JSONObject()
        .put("type", "raster-dem")
        .put("url", "pmtiles://file://${fileFor(context, pack).absolutePath}")
        .put("encoding", "terrarium")
        .put("tileSize", 512)

    private fun shading(pack: Pack, minzoom: Int) = JSONObject()
        .put("id", "shade@${pack.id}").put("type", "hillshade").put("source", pack.id).put("minzoom", minzoom)
        .put(
            "paint",
            JSONObject()
                // Lit from the north-west of the map, however the map is turned.
                .put("hillshade-illumination-anchor", "map")
                // Kept faint, so roads and labels stay in front.
                .put("hillshade-exaggeration", 0.25)
                .put("hillshade-shadow-color", "#8c7d6e")
                .put("hillshade-accent-color", "#8c7d6e")
                .put("hillshade-highlight-color", "rgba(255,255,255,0.5)"),
        )

    private fun area(bounds: List<Double>): JSONObject {
        val (west, south, east, north) = bounds
        val ring = JSONArray()
        for ((lon, lat) in listOf(west to south, east to south, east to north, west to north, west to south)) {
            ring.put(JSONArray().put(lon).put(lat))
        }
        val polygon = JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(ring))
        return JSONObject().put("type", "geojson")
            .put("data", JSONObject().put("type", "Feature").put("properties", JSONObject()).put("geometry", polygon))
    }
}

/**
 * Brings the installed maps up to a catalog, in the background: from [local] files where given (a USB
 * drive), otherwise downloaded. An interrupted download carries on where it stopped, and the old maps
 * stay until every new file has checked out. Listeners are called on a background thread.
 */
object MapUpdate {
    /** How far along, or null when nothing is being fetched. */
    @Volatile var percent: Int? = null
        private set
    @Volatile var onProgress: (() -> Unit)? = null
    @Volatile var onInstalled: (() -> Unit)? = null

    /** The download was stopped by [cancel]; what had arrived is kept. */
    class Cancelled : IOException("Cancelled")

    @Volatile private var cancelled = false
    @Volatile private var discarding = false
    @Volatile private var connection: HttpURLConnection? = null

    /** Stops the download under way, if there is one. The next one carries on from where this got to. */
    fun cancel() {
        if (percent == null) return
        cancelled = true
        // Unblocks a read on a stalled link. Closing a connection counts as network use.
        connection?.let { thread { it.disconnect() } }
    }

    /** Stops any download and deletes what unfinished ones have left. */
    fun discard(context: Context) {
        if (percent == null) {
            MapStore.leftovers(context).forEach { it.delete() }
        } else {
            discarding = true
            cancel()
        }
    }

    private fun stopIfCancelled() {
        if (cancelled) throw Cancelled()
    }

    fun start(context: Context, catalog: MapCatalog, local: Map<String, File>, done: (failure: Throwable?) -> Unit) {
        if (percent != null) return
        percent = 0
        cancelled = false
        discarding = false
        thread(name = "map-update") {
            val result = runCatching { fetch(context, catalog, local) }
            result.onFailure { Log.e(TAG, "Map update failed", it) }
            // Cancelling can surface as whatever error the closed connection gave.
            val failure = result.exceptionOrNull()?.let { if (cancelled) Cancelled() else it }
            connection = null
            if (discarding) MapStore.leftovers(context).forEach { it.delete() }
            percent = null
            onProgress?.invoke()
            if (failure == null) onInstalled?.invoke()
            done(failure)
        }
    }

    private fun fetch(context: Context, catalog: MapCatalog, local: Map<String, File>) {
        val wanted = catalog.packs.filterNot { MapStore.has(context, it) }
        val total = wanted.sumOf { it.size }.coerceAtLeast(1)
        val partials = wanted.associateWith { File(MapStore.fileFor(context, it).path + ".part") }
        val needed = wanted.sumOf { it.size - partials.getValue(it).length() }
        val free = context.filesDir.usableSpace
        if (free < needed + SPARE_BYTES) {
            throw IOException("Not enough free space: ${(needed + SPARE_BYTES) / 1_000_000} MB needed, ${free / 1_000_000} MB free")
        }

        var before = 0L
        for (pack in wanted) {
            stopIfCancelled()
            val partial = partials.getValue(pack)
            val progress = { bytes: Long ->
                val now = ((before + bytes) * 100 / total).toInt()
                if (now != percent) {
                    percent = now
                    onProgress?.invoke()
                }
            }
            val source = local[pack.id]
            if (source != null) {
                source.inputStream().use { copy(it, partial, false, progress) }
            } else {
                download(pack, partial, progress)
            }
            if (partial.length() != pack.size || sha256(partial) != pack.sha256) {
                partial.delete()
                throw IOException("${pack.file} is damaged")
            }
            if (!partial.renameTo(MapStore.fileFor(context, pack))) throw IOException("Could not save ${pack.file}")
            before += pack.size
        }
        MapStore.save(context, catalog)
    }

    private fun download(pack: Pack, partial: File, progress: (Long) -> Unit) {
        if (partial.length() > pack.size) partial.delete()
        val from = partial.length()
        if (from == pack.size) return
        val connection = openConnection(pack.url)
        this.connection = connection
        stopIfCancelled()
        if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
        val resumed = connection.responseCode == 206
        connection.inputStream.use { copy(it, partial, resumed, progress) }
    }

    private fun copy(input: InputStream, target: File, append: Boolean, progress: (Long) -> Unit) {
        var written = if (append) target.length() else 0L
        FileOutputStream(target, append).use { output ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                stopIfCancelled()
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                written += count
                progress(written)
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                stopIfCancelled()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
