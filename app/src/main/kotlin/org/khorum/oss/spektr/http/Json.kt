package org.khorum.oss.spektr.http

import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

/** The JSON mapper for response bodies and Spektr's own JSON. Kotlin classes map as they do with Jackson's Kotlin module. */
object Json {
    val mapper: JsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .build()

    fun write(value: Any): String = mapper.writeValueAsString(value)
}
