package io.github.samolego.canta.data.community

import kotlinx.serialization.Serializable

/** Exactly the two fields shown in the local preview and sent with a confirmed application. */
@Serializable
data class ResearchApp(val packageName: String, val name: String)
