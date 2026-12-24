package com.example.ui.navigation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.navigation.NavHostController

internal fun NavHostController.navigateSingleTop(route: AppRoute) {
  navigate(route) { launchSingleTop = true }
}

internal fun Context.findActivity(): Activity? {
  var current: Context = this
  while (current is ContextWrapper) {
    if (current is Activity) return current
    current = current.baseContext
  }
  return null
}
