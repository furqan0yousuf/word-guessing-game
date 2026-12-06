package com.wordguessing.game

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*

object NotificationBell {
    private val listeners = mutableMapOf<Activity, Pair<DatabaseReference, ValueEventListener>>()

    fun addToLayout(activity: Activity, parent: LinearLayout) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 8)
        }
        val frame = FrameLayout(activity)
        val bell = Button(activity).apply {
            text = "🔔 Notifications"
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.rgb(53, 75, 63))
            setOnClickListener {
                activity.startActivity(Intent(activity, NotificationCenterActivity::class.java))
            }
        }
        frame.addView(bell, FrameLayout.LayoutParams(-2, -2, Gravity.END))
        val badge = TextView(activity).apply {
            text = "0"
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.RED)
            setPadding(7, 2, 7, 2)
            visibility = android.view.View.GONE
        }
        frame.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        row.addView(frame)
        parent.addView(row, LinearLayout.LayoutParams(-1, -2))

        fun watch(uid: String) {
            val ref = FirebaseDatabase.getInstance().reference.child("playerNotifications").child(uid)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (activity.isFinishing || activity.isDestroyed) return
                    val unread = snapshot.children.count { it.child("read").getValue(Boolean::class.java) != true }
                    badge.text = if (unread > 99) "99+" else unread.toString()
                    badge.visibility = if (unread > 0) android.view.View.VISIBLE else android.view.View.GONE
                }
                override fun onCancelled(error: DatabaseError) {
                    // Notifications remain optional; do not interrupt gameplay.
                }
            }
            ref.addValueEventListener(listener)
            listeners.remove(activity)?.let { it.first.removeEventListener(it.second) }
            listeners[activity] = ref to listener
        }

        val current = FirebaseAuth.getInstance().currentUser
        if (current != null) watch(current.uid)
        else FirebaseAuth.getInstance().signInAnonymously()
            .addOnSuccessListener { watch(it.user?.uid ?: return@addOnSuccessListener) }
            .addOnFailureListener {
                Toast.makeText(activity, "Notifications are unavailable right now.", Toast.LENGTH_SHORT).show()
            }
    }

    fun detach(activity: Activity) {
        listeners.remove(activity)?.let { it.first.removeEventListener(it.second) }
    }
}
