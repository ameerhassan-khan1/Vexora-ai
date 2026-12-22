package com.vexora.ai

/**
 * Central registry for Vexora's modular feature surfaces.
 *
 * To introduce a new app feature, add a descriptor here and implement its
 * destination/handler in the owning feature module. Keep network credentials
 * and provider-specific logic outside the UI layer.
 */
data class VexoraFeature(
    val id: String,
    val title: String,
    val description: String,
    val category: String,
    val availability: FeatureAvailability = FeatureAvailability.PLANNED
)

enum class FeatureAvailability {
    AVAILABLE,
    PLANNED,
    DISABLED
}

object VexoraFeatureRegistry {
    val items: List<VexoraFeature> = listOf(
        VexoraFeature("files", "Files & Documents", "Read and organize supported files", "Files"),
        VexoraFeature("productivity", "Productivity", "Tasks, notes and calendar tools", "Productivity"),
        VexoraFeature("developer", "Developer Tools", "Code and project utilities", "Developer"),
        VexoraFeature("knowledge", "Knowledge", "Search connected knowledge sources", "Knowledge")
    )

    fun find(id: String): VexoraFeature? = items.firstOrNull { it.id == id }
}
