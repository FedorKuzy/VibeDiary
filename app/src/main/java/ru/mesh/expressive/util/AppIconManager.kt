package ru.mesh.expressive.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import ru.mesh.expressive.R

enum class AppIconOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val aliasClassName: String,
    val iconRes: Int
) {
    DEFAULT(
        id = "DEFAULT",
        title = "Expressive",
        subtitle = "По умолчанию",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasDefault",
        iconRes = R.mipmap.ic_launcher
    ),
    MESH(
        id = "MESH",
        title = "Обычный МЭШ",
        subtitle = "Классическая",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasMesh",
        iconRes = R.mipmap.ic_launcher_mesh
    ),
    COLLEGE(
        id = "COLLEGE",
        title = "МЭШ Колледж",
        subtitle = "Синяя",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasCollege",
        iconRes = R.mipmap.ic_launcher_college
    ),
    VIBE_01(
        id = "VIBE_01",
        title = "Неон V",
        subtitle = "Ультрафиолет",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe01",
        iconRes = R.mipmap.ic_launcher_vibe_01
    ),
    VIBE_02(
        id = "VIBE_02",
        title = "Дневник",
        subtitle = "Лазурь",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe02",
        iconRes = R.mipmap.ic_launcher_vibe_02
    ),
    VIBE_03(
        id = "VIBE_03",
        title = "Искра",
        subtitle = "Закат",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe03",
        iconRes = R.mipmap.ic_launcher_vibe_03
    ),
    VIBE_04(
        id = "VIBE_04",
        title = "Академия",
        subtitle = "Изумруд",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe04",
        iconRes = R.mipmap.ic_launcher_vibe_04
    ),
    VIBE_05(
        id = "VIBE_05",
        title = "Кристалл",
        subtitle = "Арктика",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe05",
        iconRes = R.mipmap.ic_launcher_vibe_05
    ),
    VIBE_06(
        id = "VIBE_06",
        title = "Молния",
        subtitle = "Энергия",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe06",
        iconRes = R.mipmap.ic_launcher_vibe_06
    ),
    VIBE_07(
        id = "VIBE_07",
        title = "Ракета",
        subtitle = "Космос",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe07",
        iconRes = R.mipmap.ic_launcher_vibe_07
    ),
    VIBE_08(
        id = "VIBE_08",
        title = "Пламя",
        subtitle = "Коралл",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe08",
        iconRes = R.mipmap.ic_launcher_vibe_08
    ),
    VIBE_09(
        id = "VIBE_09",
        title = "Корона",
        subtitle = "Золото",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe09",
        iconRes = R.mipmap.ic_launcher_vibe_09
    ),
    VIBE_10(
        id = "VIBE_10",
        title = "Щит",
        subtitle = "Лесной",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe10",
        iconRes = R.mipmap.ic_launcher_vibe_10
    ),
    VIBE_11(
        id = "VIBE_11",
        title = "Компас",
        subtitle = "Океан",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe11",
        iconRes = R.mipmap.ic_launcher_vibe_11
    ),
    VIBE_12(
        id = "VIBE_12",
        title = "Атом",
        subtitle = "Квант",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe12",
        iconRes = R.mipmap.ic_launcher_vibe_12
    ),
    VIBE_13(
        id = "VIBE_13",
        title = "Полночь",
        subtitle = "Луна",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe13",
        iconRes = R.mipmap.ic_launcher_vibe_13
    ),
    VIBE_14(
        id = "VIBE_14",
        title = "Рассвет",
        subtitle = "Солнце",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe14",
        iconRes = R.mipmap.ic_launcher_vibe_14
    ),
    VIBE_15(
        id = "VIBE_15",
        title = "Пульс",
        subtitle = "Розовый",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe15",
        iconRes = R.mipmap.ic_launcher_vibe_15
    ),
    VIBE_16(
        id = "VIBE_16",
        title = "Поток",
        subtitle = "Бирюза",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe16",
        iconRes = R.mipmap.ic_launcher_vibe_16
    ),
    VIBE_17(
        id = "VIBE_17",
        title = "Куб",
        subtitle = "Кобальт",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe17",
        iconRes = R.mipmap.ic_launcher_vibe_17
    ),
    VIBE_18(
        id = "VIBE_18",
        title = "Волна",
        subtitle = "Аква",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe18",
        iconRes = R.mipmap.ic_launcher_vibe_18
    ),
    VIBE_19(
        id = "VIBE_19",
        title = "Перо",
        subtitle = "Слива",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe19",
        iconRes = R.mipmap.ic_launcher_vibe_19
    ),
    VIBE_20(
        id = "VIBE_20",
        title = "Пятёрка",
        subtitle = "Отлично",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe20",
        iconRes = R.mipmap.ic_launcher_vibe_20
    ),
    VIBE_21(
        id = "VIBE_21",
        title = "Сова",
        subtitle = "Бронза",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe21",
        iconRes = R.mipmap.ic_launcher_vibe_21
    ),
    VIBE_22(
        id = "VIBE_22",
        title = "Сатурн",
        subtitle = "Орбита",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe22",
        iconRes = R.mipmap.ic_launcher_vibe_22
    ),
    VIBE_23(
        id = "VIBE_23",
        title = "Ритм",
        subtitle = "Фуксия",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe23",
        iconRes = R.mipmap.ic_launcher_vibe_23
    ),
    VIBE_24(
        id = "VIBE_24",
        title = "Закладка",
        subtitle = "Рубин",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe24",
        iconRes = R.mipmap.ic_launcher_vibe_24
    ),
    VIBE_25(
        id = "VIBE_25",
        title = "Фокус",
        subtitle = "Янтарь",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe25",
        iconRes = R.mipmap.ic_launcher_vibe_25
    ),
    VIBE_26(
        id = "VIBE_26",
        title = "Портал",
        subtitle = "Неон",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe26",
        iconRes = R.mipmap.ic_launcher_vibe_26
    ),
    VIBE_27(
        id = "VIBE_27",
        title = "Гексагон",
        subtitle = "Графит",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe27",
        iconRes = R.mipmap.ic_launcher_vibe_27
    ),
    VIBE_28(
        id = "VIBE_28",
        title = "Лист",
        subtitle = "Нефрит",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe28",
        iconRes = R.mipmap.ic_launcher_vibe_28
    ),
    VIBE_29(
        id = "VIBE_29",
        title = "Кубок",
        subtitle = "Победа",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe29",
        iconRes = R.mipmap.ic_launcher_vibe_29
    ),
    VIBE_30(
        id = "VIBE_30",
        title = "Стекло",
        subtitle = "Liquid Glass",
        aliasClassName = "ru.mesh.expressive.MainActivityAliasVibe30",
        iconRes = R.mipmap.ic_launcher_vibe_30
    )
}

object AppIconManager {

    fun getActiveIcon(context: Context): AppIconOption {
        val pm = context.packageManager
        val pkg = context.packageName
        for (option in AppIconOption.entries) {
            val state = pm.getComponentEnabledSetting(ComponentName(pkg, option.aliasClassName))
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                return option
            }
        }
        return AppIconOption.DEFAULT
    }

    fun setAppIcon(context: Context, target: AppIconOption): Boolean {
        val current = getActiveIcon(context)
        if (current == target) return false

        val pm = context.packageManager
        val pkg = context.packageName

        // Enable target alias first so launcher always sees at least one active LAUNCHER entry
        pm.setComponentEnabledSetting(
            ComponentName(pkg, target.aliasClassName),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )

        for (option in AppIconOption.entries) {
            if (option != target) {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, option.aliasClassName),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
        return true
    }
}
