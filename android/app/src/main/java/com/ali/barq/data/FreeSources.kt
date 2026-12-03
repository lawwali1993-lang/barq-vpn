package com.ali.barq.data

/**
 * Public, frequently-updated free server collections (community aggregators).
 * They are run by unknown volunteers: fine for unblocking/location change, not for sensitive logins.
 */
object FreeSources {
    data class Source(val id: String, val name: String, val url: String)

    val ALL = listOf(
        Source("barry", "barry-far", "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/All_Configs_Sub.txt"),
        Source("mahdi", "V2RayAggregator", "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge.txt"),
        Source("rooster", "openproxylist", "https://raw.githubusercontent.com/roosterkid/openproxylist/main/V2RAY_RAW.txt"),
        Source("10ium", "10ium HighSpeed", "https://raw.githubusercontent.com/10ium/free-config/main/HighSpeed.txt"),
        Source("v2root", "V2RayRoot", "https://raw.githubusercontent.com/V2RayRoot/V2RayConfig/main/Config/vless.txt"),
        Source("kwin", "TelegramV2rayCollector", "https://raw.githubusercontent.com/Kwinshadow/TelegramV2rayCollector/main/sublinks/mix.txt"),
        Source("hans", "hans-thomas", "https://raw.githubusercontent.com/hans-thomas/v2ray-subscription/master/servers.txt"),
        Source("mosi", "FREE2CONFIG hy2", "https://raw.githubusercontent.com/Mosifree/-FREE2CONFIG/main/T,H"),
        Source("matin", "MatinGhanbari", "https://raw.githubusercontent.com/MatinGhanbari/v2ray-configs/main/subscriptions/v2ray/all_sub.txt"),
    )
}
