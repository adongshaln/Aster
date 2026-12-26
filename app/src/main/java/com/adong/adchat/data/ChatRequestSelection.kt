package com.adong.adchat.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Persist identifiers only. Never copy API credentials or project documents into a reply. */
data class ChatRequestSelection(
    val profileId: String,
    val destination: String,
    val projectId: String?,
    val materials: List<String>,
    val books: List<String>,
    val projectDigest: String,
    // A one-off model can be reused for this reply until the user explicitly picks another route.
    val retryWithTurnModel: Boolean = false
) {
    internal fun encode() = JSONObject()
        .put("profile", profileId).put("destination", destination).put("project", projectId)
        .put("materials", JSONArray(materials)).put("books", JSONArray(books)).put("digest", projectDigest)
        .apply { if (retryWithTurnModel) put("turnModel", true) }

    internal fun matches(profile: ApiProfile, project: WorkspaceProject?): Boolean =
        profileId == profile.id && destination == destinationOf(profile) &&
            projectId == project?.id && projectDigest == digestOf(project, materials)

    companion object {
        private fun fingerprint(text: String) = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

        private fun destinationOf(profile: ApiProfile) = fingerprint(
            listOf(profile.baseUrl.trimEnd('/'), profile.chatPath, profile.responsesPath, profile.messagesPath, profile.apiFormat).joinToString("\n")
        )

        private fun digestOf(project: WorkspaceProject?, materials: List<String>): String {
            if (project == null) return ""
            return fingerprint(project.contextText(materials.toSet()) + "\n" + JSONArray(project.skillSources))
        }

        internal fun capture(
            profile: ApiProfile, project: WorkspaceProject?, materials: List<String>, books: List<String>,
            retryWithTurnModel: Boolean = false
        ) = ChatRequestSelection(profile.id, destinationOf(profile), project?.id, materials, books,
            digestOf(project, materials), retryWithTurnModel)

        internal fun decode(value: JSONObject): ChatRequestSelection {
            fun ids(key: String): List<String> {
                val array = value.getJSONArray(key)
                return List(array.length()) { array.getString(it) }
            }
            return ChatRequestSelection(value.getString("profile"), value.getString("destination"),
                value.optString("project").ifBlank { null }, ids("materials"), ids("books"), value.getString("digest"),
                value.optBoolean("turnModel", false))
        }
    }
}
