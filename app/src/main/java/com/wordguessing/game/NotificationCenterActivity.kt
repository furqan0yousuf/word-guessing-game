package com.wordguessing.game

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*

class NotificationCenterActivity : Activity() {
    private val db = FirebaseDatabase.getInstance().reference
    private var ref: DatabaseReference? = null
    private var listener: ValueEventListener? = null
    private lateinit var list: LinearLayout
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) { finish(); return }
        ref = db.child("playerNotifications").child(uid)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 20, 18, 20)
            setBackgroundColor(Color.rgb(247, 249, 245))
        }
        root.addView(TextView(this).apply {
            text = "Notifications"; textSize = 24f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(53, 75, 63)); setPadding(0, 0, 0, 12)
        })
        val back = Button(this).apply { text = "Back"; isAllCaps = false }
        back.setOnClickListener { finish() }
        root.addView(back)
        empty = TextView(this).apply {
            text = "No notifications yet."; textSize = 14f
            setTextColor(Color.rgb(105, 119, 108)); setPadding(0, 18, 0, 12)
        }
        root.addView(empty)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this); scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                list.removeAllViews()
                val entries = snapshot.children.sortedByDescending {
                    it.child("createdAt").getValue(Long::class.java) ?: 0L
                }
                empty.visibility = if (entries.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
                entries.forEach { item ->
                    val id = item.key ?: return@forEach
                    val title = item.child("title").getValue(String::class.java) ?: "FySi notification"
                    val message = item.child("message").getValue(String::class.java) ?: ""
                    val read = item.child("read").getValue(Boolean::class.java) == true
                    val card = LinearLayout(this@NotificationCenterActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(14, 12, 14, 12)
                        setBackgroundColor(Color.WHITE)
                    }
                    card.addView(TextView(this@NotificationCenterActivity).apply {
                        text = (if (read) "" else "•  ") + title
                        textSize = 16f; typeface = Typeface.DEFAULT_BOLD
                        setTextColor(if (read) Color.DKGRAY else Color.rgb(170, 35, 35))
                    })
                    card.addView(TextView(this@NotificationCenterActivity).apply {
                        text = message; textSize = 14f
                        setTextColor(Color.rgb(70, 80, 72)); setPadding(0, 7, 0, 5)
                    })
                    val whenAt = item.child("createdAt").getValue(Long::class.java) ?: 0L
                    card.addView(TextView(this@NotificationCenterActivity).apply {
                        text = if (whenAt > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(whenAt)) else ""
                        textSize = 11f; setTextColor(Color.GRAY)
                    })
                    if (!read) card.setOnClickListener {
                        ref?.child(id)?.child("read")?.setValue(true)
                            ?.addOnFailureListener { Toast.makeText(this@NotificationCenterActivity, "Could not mark as read.", Toast.LENGTH_SHORT).show() }
                    }
                    list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10 })
                }
            }
            override fun onCancelled(error: DatabaseError) {
                Toast.makeText(this@NotificationCenterActivity, "Could not load notifications: ${error.message}", Toast.LENGTH_LONG).show()
            }
        }
        ref?.addValueEventListener(listener!!)
    }

    override fun onDestroy() {
        if (listener != null) ref?.removeEventListener(listener!!)
        super.onDestroy()
    }
}
