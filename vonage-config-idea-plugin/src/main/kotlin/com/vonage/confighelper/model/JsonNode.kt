package com.vonage.confighelper.model

sealed class JsonNode {
    abstract val key: String

    data class ObjectNode(
        override val key: String,
        val children: List<JsonNode>
    ) : JsonNode()

    data class ArrayNode(
        override val key: String,
        val children: List<JsonNode>
    ) : JsonNode()

    data class ValueNode(
        override val key: String,
        val value: String,
        val type: ValueType = ValueType.STRING,
    ) : JsonNode()

    data class ErrorNode(
        override val key: String,
        val error: String
    ) : JsonNode()

    enum class ValueType {
        STRING,
        BOOLEAN,
        NUMBER,
        NULL,
    }
}
