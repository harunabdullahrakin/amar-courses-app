package com.example.core.network

import com.squareup.moshi.FromJson
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.ToJson

/**
 * Wrapper type for fields that may arrive from D1/SQLite as numeric 0/1 OR JSON boolean true/false.
 * Example: GET /api/continue-watching returns numeric completed (0/1), while POST /api/progress sends Boolean.
 * Using a dedicated value wrapper avoids Moshi KSP2 @JsonQualifier proxy issues.
 */
data class FlexBool(val value: Boolean)

class FlexBooleanAdapter {
    @FromJson
    fun fromJson(reader: JsonReader): FlexBool? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.BOOLEAN -> FlexBool(reader.nextBoolean())
            JsonReader.Token.NUMBER -> FlexBool(reader.nextInt() != 0)
            JsonReader.Token.STRING -> {
                val raw = reader.nextString().trim().lowercase()
                FlexBool(raw == "true" || raw == "1")
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    @ToJson
    fun toJson(writer: JsonWriter, value: FlexBool?) {
        if (value == null) {
            writer.nullValue()
        } else {
            writer.value(value.value)
        }
    }
}
