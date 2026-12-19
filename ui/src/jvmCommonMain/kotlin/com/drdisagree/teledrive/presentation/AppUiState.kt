package com.drdisagree.teledrive.presentation

import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.AccentColor
import com.drdisagree.teledrive.domain.model.AccentLevel
import com.drdisagree.teledrive.domain.model.AppLanguage

data class AppUiState(
    val loading: Boolean = true,
    val onboardingComplete: Boolean = false,
    val theme: AppTheme = AppTheme.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val dynamicColor: Boolean = true,
    val accentColor: AccentColor = AccentColor.BLUE,
    val accentLevel: AccentLevel = AccentLevel.MEDIUM,
    val compactLayout: Boolean = false,
    val showThumbnailPills: Boolean = true,
    val lastSection: String? = null,
    val lastFilesFolderId: String? = null,
    val locked: Boolean = false,
    val viewMode: com.drdisagree.teledrive.domain.model.ViewMode =
        com.drdisagree.teledrive.domain.model.ViewMode.GRID,
    val gridSize: Int = 3
)
