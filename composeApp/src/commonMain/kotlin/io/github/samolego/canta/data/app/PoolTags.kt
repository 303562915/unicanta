package io.github.samolego.canta.data.app

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 冻结池里的一个标签分组：名字 + 属于它的包名。
 *
 * 一个包可以同时属于多个标签（Hail 的 `tagIdList` 也是多对多）；标签只影响"在池子里怎么分组
 * 看"，不改变它冻没冻。存储走 `AppSettingsProto.poolTags` 的 JSON 字符串。
 */
@Serializable
data class PoolTag(
    val name: String,
    val packages: List<String> = emptyList(),
)

/** [PoolTag] 的集合，序列化成 JSON 存在设置里。 */
@Serializable
private data class PoolTagsBlob(
    val tags: List<PoolTag> = emptyList(),
)

private val poolTagsJson = Json { ignoreUnknownKeys = true }

/** 解析设置里的标签 JSON；坏了就当没有标签，不让一个坏字符串把整页撑崩。 */
fun decodePoolTags(raw: String): List<PoolTag> {
    if (raw.isBlank()) return emptyList()
    return runCatching { poolTagsJson.decodeFromString<PoolTagsBlob>(raw).tags }
        .getOrDefault(emptyList())
        .filter { it.name.isNotBlank() }
        // 名字是标签的唯一键：旧数据/手改过的 JSON 里出现重名会让列表和分组都乱。
        .distinctBy { it.name }
}

/** 把标签列表写回设置用的 JSON。 */
fun encodePoolTags(tags: List<PoolTag>): String =
    poolTagsJson.encodeToString(PoolTagsBlob.serializer(), PoolTagsBlob(tags))

/** 这个包属于哪些标签。 */
fun List<PoolTag>.labelsOf(packageName: String): List<String> =
    filter { packageName in it.packages }.map { it.name }

/** 把 [tag] 加到 [packageName] 上；标签不存在就什么都不做（标签由「新建」创建）。 */
fun List<PoolTag>.withPackage(tag: String, packageName: String): List<PoolTag> =
    map { item ->
        if (item.name == tag && packageName !in item.packages) {
            item.copy(packages = item.packages + packageName)
        } else {
            item
        }
    }

/** 把 [packageName] 从 [tag] 里拿掉。 */
fun List<PoolTag>.withoutPackage(tag: String, packageName: String): List<PoolTag> =
    map { item ->
        if (item.name == tag) item.copy(packages = item.packages - packageName) else item
    }

/** 把 [packageName] 从所有标签里拿掉（移出池子时用）。 */
fun List<PoolTag>.withoutPackageEverywhere(packageName: String): List<PoolTag> =
    map { item -> item.copy(packages = item.packages - packageName) }
