package ru.mesh.expressive.feature.schoolmap

import android.content.Context
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Персистентное хранилище карты школы [SchoolMapConfig] и калибровки барометра
 * в `SharedPreferences("vibe_school_map_v1")`.
 */
object SchoolMapStore {
    const val PREFS_NAME = "vibe_school_map_v1"
    private const val KEY_MAP_JSON = "school_map_config_json"
    private const val KEY_BARO_CALIBRATION_JSON = "barometer_calibration_json"

    private val gson = Gson()

    private val _mapState = MutableStateFlow<SchoolMapConfig?>(null)
    val mapState: StateFlow<SchoolMapConfig?> = _mapState.asStateFlow()

    @Volatile
    private var loadedFromPrefs = false

    fun load(context: Context?): SchoolMapConfig? {
        if (context == null) return _mapState.value
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_MAP_JSON, null)
        }.getOrNull()
        val parsed = if (!raw.isNullOrBlank()) {
            parseSchoolMapJson(raw).getOrNull()
        } else {
            null
        }
        loadedFromPrefs = true
        _mapState.value = parsed
        return parsed
    }

    fun current(context: Context? = null): SchoolMapConfig? =
        if (!loadedFromPrefs && context != null) load(context) else _mapState.value

    fun save(context: Context?, config: SchoolMapConfig): SchoolMapConfig {
        loadedFromPrefs = true
        _mapState.value = config
        if (context != null) {
            val json = serializeSchoolMapJson(config)
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_MAP_JSON, json)
                    .apply()
            }
        }
        return config
    }

    fun clear(context: Context?) {
        loadedFromPrefs = true
        _mapState.value = null
        if (context != null) {
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_MAP_JSON)
                    .apply()
            }
        }
    }

    fun loadCalibration(context: Context?): BarometerCalibration? {
        if (context == null) return null
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_BARO_CALIBRATION_JSON, null)
        }.getOrNull() ?: return null
        return runCatching {
            gson.fromJson(raw, BarometerCalibration::class.java)
                ?.takeIf { it.refPressureHpa.isFinite() && it.refPressureHpa in 300f..1200f }
        }.getOrNull()
    }

    fun saveCalibration(context: Context?, calibration: BarometerCalibration?) {
        if (context == null) return
        runCatching {
            val editor = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
            if (calibration == null) {
                editor.remove(KEY_BARO_CALIBRATION_JSON)
            } else {
                editor.putString(KEY_BARO_CALIBRATION_JSON, gson.toJson(calibration))
            }
            editor.apply()
        }
    }
}
