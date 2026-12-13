package com.example.ishnkschedule.cache

import com.example.ishnkschedule.model.StudyGroup

/**
 * Заготовка каталога групп для будущего выбора по названию.
 * Сейчас известна одна группа; когда появится список с сайта,
 * его можно будет положить сюда, не меняя остальной код.
 */
object GroupCatalog {

    val knownGroups: List<StudyGroup> = listOf(
        StudyGroup(id = "550", title = "РМ-26")
    )

    fun byId(id: String): StudyGroup? = knownGroups.firstOrNull { it.id == id }

    fun titleFor(id: String): String = byId(id)?.title ?: id

    fun default(): StudyGroup = knownGroups.first()
}
