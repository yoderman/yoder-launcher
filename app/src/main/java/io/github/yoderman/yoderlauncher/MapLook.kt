package io.github.yoderman.yoderlauncher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * How the map is coloured, by day and by night. Styles 1 to 3 are the reference's, picked by eye from
 * photos of it; the night maps are our own.
 */
enum class MapLook(
    private val land: String,
    private val block: String,
    private val park: String,
    private val water: String,
    private val building: String,
    private val road: String,
    private val casing: String,
    private val sideRoad: String,
    private val highway: String,
    private val highwayCasing: String,
    private val ink: String = "#2c2a28",
    private val halo: String = "rgba(255,255,255,.75)",
) {
    STYLE_1(
        "#c5cede", "#bac4d8", "#a3bcae", "#5479b8", "#b1bbd1", "#6d92c6", "#587bae", "#7d9ecb", "#e0771f", "#a9561a",
        ink = "#1e2c4a",
    ),
    STYLE_2("#cbcacd", "#c2c1c6", "#9fc779", "#749fe0", "#b9b8be", "#f1ee9f", "#aaa870", "#eeecb4", "#df6e1d", "#9f4d14"),
    STYLE_3(
        "#beb8d6", "#b2accd", "#68b3b6", "#465cbc", "#a8a2c6", "#f0eeb6", "#8a87a6", "#eceabf", "#eda443", "#a96f22",
        ink = "#25224a",
    ),
    NAVY(
        "#151b31", "#19203a", "#172f30", "#0b2b57", "#212a48", "#56639a", "#0f1428", "#3b4670", "#c9772f", "#5a3310",
        ink = "#dce1f8", halo = "rgba(10,12,24,.9)",
    ),
    NEAR_BLACK(
        "#111315", "#15181b", "#132219", "#0b2032", "#1d2125", "#565d66", "#07080a", "#383e45", "#b86a28", "#4e2c0e",
        ink = "#d8dbdf", halo = "rgba(8,9,10,.9)",
    );


    /** Colours [style] and thins it out, so that less crowds the roads. */
    fun paint(style: String): String {
        val json = JSONObject(style)
        val layers = json.getJSONArray("layers")
        for (index in 0 until layers.length()) {
            val layer = layers.getJSONObject(index)
            thin(layer)
            colour(layer)
        }
        return json.toString()
    }

    private fun thin(layer: JSONObject) {
        // Installed maps repeat each layer for each pack, as "name@pack".
        val id = layer.getString("id").substringBefore('@')
        when {
            id == "poi-level-2" || id == "poi-level-3" || HIDDEN.containsMatchIn(id) -> hide(layer)
            id == "poi-level-1" -> {
                exclude(layer, "bus", "parking")
                part(layer, "layout").put("text-padding", PLACE_SPACING).put("icon-padding", PLACE_SPACING)
            }
            SIDE_ROAD.containsMatchIn(id) -> exclude(layer, "service", "track")
        }
        if (layer.getString("type") != "line" || !ROAD.containsMatchIn(id) || "rail" in id) return
        val stops = layer.optJSONObject("paint")?.optJSONObject("line-width")?.optJSONArray("stops") ?: return
        // Every road is drawn wider than the style has it, side roads by less.
        val scale = if ("minor" in id) ROAD_WIDTH * SIDE_ROAD_WIDTH else ROAD_WIDTH
        for (index in 0 until stops.length()) {
            val stop = stops.getJSONArray(index)
            stop.put(1, stop.getDouble(1) * scale)
        }
    }

    private fun colour(layer: JSONObject) {
        val id = layer.getString("id").substringBefore('@')
        val type = layer.getString("type")
        val paint = part(layer, "paint")
        val key = when (type) {
            "background" -> "background-color"
            "fill" -> "fill-color"
            "line" -> "line-color"
            "fill-extrusion" -> "fill-extrusion-color"
            else -> null
        }
        when {
            type == "hillshade" -> if (this in nights) {
                paint.put("hillshade-shadow-color", "#05070c").put("hillshade-accent-color", "#05070c")
                    .put("hillshade-highlight-color", "rgba(255,255,255,0.12)")
            }
            type == "symbol" -> if (paint.has("text-color") && "shield" !in id) {
                paint.put("text-color", ink).put("text-halo-color", halo).put("text-halo-width", 1.2)
            }
            key == null -> {}
            id == "background" || id == "cover" -> paint.put(key, land)
            "water" in id -> if (id == "water-pattern") hide(layer) else paint.put(key, water)
            GREEN.containsMatchIn(id) -> {
                paint.put(key, park)
                paint.remove("fill-opacity")
            }
            id.startsWith("landuse") -> paint.put(key, block)
            id.startsWith("building") -> {
                paint.put(key, building)
                paint.remove("fill-outline-color")
            }
            "aeroway" in id -> paint.put(key, if ("casing" in id) casing else block)
            "area" in id || "pier" in id -> {
                paint.put(key, land)
                paint.remove("fill-outline-color")
            }
            "railway" in id -> {}
            "path" in id -> paint.put(key, casing)
            ROAD.containsMatchIn(id) -> {
                val edge = "casing" in id
                paint.put(
                    key,
                    when {
                        MAIN_ROAD.containsMatchIn(id) -> if (edge) highwayCasing else highway
                        edge -> casing
                        "minor" in id || "service" in id -> sideRoad
                        else -> road
                    },
                )
            }
        }
    }

    private fun part(layer: JSONObject, name: String) =
        layer.optJSONObject(name) ?: JSONObject().also { layer.put(name, it) }

    private fun hide(layer: JSONObject) {
        part(layer, "layout").put("visibility", "none")
    }

    /** Leaves features of these classes out of the layer. */
    private fun exclude(layer: JSONObject, vararg classes: String) {
        val rule = JSONArray().put("!in").put("class")
        classes.forEach { rule.put(it) }
        val filter = layer.optJSONArray("filter")
        layer.put(
            "filter",
            when {
                filter == null -> rule
                filter.getString(0) == "all" -> filter.put(rule)
                else -> JSONArray().put("all").put(filter).put(rule)
            },
        )
    }

    companion object {
        private val HIDDEN = Regex("path|steps|service-track")
        private val SIDE_ROAD = Regex("^(highway|bridge|tunnel)-(minor|name-minor)")
        private val GREEN = Regex("wood|grass|park|cemetery")
        private val ROAD = Regex("^(highway|bridge|tunnel)-")
        private val MAIN_ROAD = Regex("motorway|trunk-casing|highway-trunk$")
        private const val PLACE_SPACING = 60
        private const val SIDE_ROAD_WIDTH = 0.7
        private const val ROAD_WIDTH = 1.4

        /** The day styles to choose from in Setup. The first is the default. */
        val styles get() = listOf(STYLE_1, STYLE_2, STYLE_3)

        /** The night maps to choose from. The first is the default. */
        val nights get() = listOf(NAVY, NEAR_BLACK)

        fun style(context: Context) = saved(context, STYLE, styles)

        fun night(context: Context) = saved(context, NIGHT_STYLE, nights)

        private fun saved(context: Context, key: String, from: List<MapLook>): MapLook {
            val name = preferences(context).getString(key, null)
            return from.firstOrNull { it.name == name } ?: from.first()
        }

        fun choose(context: Context, look: MapLook) {
            preferences(context).edit().putString(if (look in nights) NIGHT_STYLE else STYLE, look.name).apply()
        }

        /** What the map should look like now. */
        fun current(context: Context) = if (Theme.dayMode) style(context) else night(context)

        private fun preferences(context: Context) = context.getSharedPreferences("map", Context.MODE_PRIVATE)

        private const val STYLE = "style"
        private const val NIGHT_STYLE = "night_style"
    }
}
