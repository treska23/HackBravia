package com.hackbravia.home

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

class HomeBootReceiver : BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val filters=mutableListOf<IntentFilter>()
        val activities=mutableListOf<ComponentName>()
        context.packageManager.getPreferredActivities(filters,activities,context.packageName)
        if(activities.indices.any { activities[it].className==HomeActivity::class.java.name && filters[it].hasCategory(Intent.CATEGORY_HOME) }) {
            context.startActivity(Intent(context,HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
