package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class VideoProjectStatus {
    PLANNING,
    RENDERING,
    STITCHING,
    COMPLETED,
    CONFIG_REQUIRED,
    FAILED
}

@Entity(tableName = "video_projects")
data class VideoProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val prompt: String,
    val totalSeconds: Int,
    val resolution: String = "1080p",
    val clipCount: Int,
    val completedClips: Int = 0,
    val clipsSummaryJson: String = "[]",
    val status: String = VideoProjectStatus.PLANNING.name,
    val statusDetail: String = "",
    val outputFilePath: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
