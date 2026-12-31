package com.afkhw.study.data

import kotlinx.serialization.Serializable

@Serializable
data class Lesson(
    val id: Long? = null,
    val number: Int? = null,
    val start: String? = null,
    val end: String? = null,
    val duration: Int? = null,
    val subject: String = "",
    val group: String = "",
    val room: String = "",
    val teacherId: Long? = null,
    val topic: String = "",
    val cancelled: Boolean = false,
    val replaced: Boolean = false,
    val transferred: Boolean = false,
    val comment: String? = null,
)

/** Вложение к домашнему заданию ЭПОС (файл или внешняя ссылка). */
@Serializable
data class HomeworkAttachment(
    val id: Long? = null,
    val name: String = "",
    val url: String? = null,
    val size: Long? = null,
    val remote: Boolean = false,
)

@Serializable
data class Homework(
    val id: Long? = null,
    val subjectId: Long? = null,
    val subject: String = "",
    val text: String = "",
    val assignedOn: String? = null,
    val required: Boolean = false,
    val ready: Boolean = false,
    val classWork: Boolean = false,
    val attachments: Int = 0,
    val files: List<HomeworkAttachment> = emptyList(),
)

@Serializable
data class Mark(
    val id: Long? = null,
    val subjectId: Long? = null,
    val subject: String = "",
    val value: String = "",
    val weight: Double? = null,
    val controlForm: String? = null,
    val exam: Boolean = false,
    val date: String? = null,
)

@Serializable
data class EcLesson(
    val id: Long? = null,
    val title: String = "",
    val start: String? = null,
    val end: String? = null,
    val ordinal: Int? = null,
    val roomId: Long? = null,
)

@Serializable
data class DayData(
    val date: String,
    val lessons: List<Lesson> = emptyList(),
    val homeworks: List<Homework> = emptyList(),
    val marks: List<Mark> = emptyList(),
    val ec: List<EcLesson> = emptyList(),
)

@Serializable
data class StudentInfo(
    val profileId: Long? = null,
    val userId: Long? = null,
    val academicYearId: Long? = null,
    val classUnitId: Long? = null,
)

@Serializable
data class EposSnapshot(
    val fetchedAt: String = "",
    val from: String? = null,
    val to: String? = null,
    val days: Map<String, DayData> = emptyMap(),
    val student: StudentInfo? = null,
)

/** Личная задача пользователя (не из ЭПОС). */
@Serializable
data class TaskItem(
    val id: String,
    val title: String,
    val date: String? = null,
    val subject: String? = null,
    val done: Boolean = false,
    val createdAt: Long = 0L,
)
