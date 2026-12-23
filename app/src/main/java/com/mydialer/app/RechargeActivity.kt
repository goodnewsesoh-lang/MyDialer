package com.mydialer.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Pick a network, scan or type the card PIN, then recharge or check airtime. */
class RechargeActivity : Activity() {

    private class Net(
        val key: String,
        val name: String,
        val color: Int,
        val textColor: Int,
        val rechargeCode: String,
        val balanceCode: String,
        val match: List<String>
    )

    private val nets = listOf(
        Net("airtel", "Airtel", 0xFFE4002B.toInt(), 0xFFFFFFFF.toInt(), "*126*PIN#", "*123#", listOf("airtel")),
        Net("mtn", "MTN", 0xFFFFCC00.toInt(), 0xFF1A1A1A.toInt(), "*555*PIN#", "*556#", listOf("mtn")),
        Net("9mobile", "9mobile", 0xFF0A4A2C.toInt(), 0xFFFFFFFF.toInt(), "*222*PIN#", "*232#", listOf("9mobile", "etisalat")),
        Net("glo", "Glo", 0xFF2EAD3B.toInt(), 0xFFFFFFFF.toInt(), "*123*PIN#", "*124#", listOf("glo"))
    )

    private var selected: Net? = null
    private val cards = HashMap<String, LinearLayout>()
    private lateinit var pinField: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.apply(this)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(AppTheme.bg)
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        val pad = Util.dp(this, 16)
        body.setPadding(pad, pad, pad, pad)
        scroll.addView(body)

        body.addView(Kit.title(this, "Recharge"))
        val sub = Util.text(this, "Choose your network", 14f, AppTheme.muted)
        sub.setPadding(Util.dp(this, 4), 0, 0, 0)
        body.addView(sub, Kit.lp(this, 0))

        // The four networks, two in a row
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        var row: LinearLayout? = null
        for ((index, n) in nets.withIndex()) {
            if (index % 2 == 0) {
                row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                grid.addView(row, Kit.lp(this, 10))
            }
            val card = tile(n)
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(Util.dp(this, 4), 0, Util.dp(this, 4), 0)
            row?.addView(card, lp)
            cards[n.key] = card
        }
        body.addView(grid, Kit.lp(this, 6))

        // The card PIN
        body.addView(Kit.sectionLabel(this, "CARD PIN"), Kit.lp(this, 22))
        val pinCard = Kit.card(this)
        pinCard.setPadding(Util.dp(this, 14), Util.dp(this, 14), Util.dp(this, 14), Util.dp(this, 14))
        pinField = EditText(this)
        pinField.hint = "Type or scan the PIN"
        pinField.inputType = InputType.TYPE_CLASS_NUMBER
        pinField.textSize = 22f
        pinField.typeface = android.graphics.Typeface.MONOSPACE
        pinField.gravity = Gravity.CENTER
        pinField.setTextColor(AppTheme.text)
        pinField.setHintTextColor(AppTheme.muted)
        pinField.background = Util.roundBg(this, AppTheme.chip, 14)
        pinField.setPadding(Util.dp(this, 12), Util.dp(this, 14), Util.dp(this, 12), Util.dp(this, 14))
        pinCard.addView(pinField, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val buttons = LinearLayout(this)
        buttons.orientation = LinearLayout.HORIZONTAL
        val scan = Kit.pill(this, "Scan card", AppTheme.brand) { startScan() }
        val go = Kit.pill(this, "Recharge", AppTheme.green) { recharge() }
        val b1 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        b1.rightMargin = Util.dp(this, 6)
        val b2 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        b2.leftMargin = Util.dp(this, 6)
        buttons.addView(scan, b1)
        buttons.addView(go, b2)
        pinCard.addView(buttons, Kit.lp(this, 12))
        body.addView(pinCard, Kit.lp(this, 8))

        status = Util.text(this, "", 13f, AppTheme.muted)
        status.setPadding(Util.dp(this, 4), Util.dp(this, 10), Util.dp(this, 4), 0)
        body.addView(status)

        val codes = Kit.card(this)
        Kit.addRow(this, codes, Kit.rowText(this, "Change recharge codes", "If a network changes its codes, you can update them here.") { codesMenu() })
        body.addView(codes, Kit.lp(this, 20))

        setContentView(scroll)
        AppTheme.style(this)

        // If only one network matches your SIM cards, choose it for you
        val matches = ArrayList<Net>()
        for (n in nets) {
            for (sim in Util.sims(this)) {
                if (n.match.any { sim.label.lowercase().contains(it) } && !matches.contains(n)) matches.add(n)
            }
        }
        if (matches.size == 1) selected = matches[0]
        refreshStyle()
    }

    private fun rechargeCode(n: Net): String = Prefs.getString(this, "rc_" + n.key, n.rechargeCode)
    private fun balanceCode(n: Net): String = Prefs.getString(this, "bc_" + n.key, n.balanceCode)

    private fun tile(n: Net): LinearLayout {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(Util.dp(this, 8), Util.dp(this, 8), Util.dp(this, 8), Util.dp(this, 8))

        val block = Util.text(this, n.name, 22f, n.textColor, true)
        block.gravity = Gravity.CENTER
        block.background = Util.roundBg(this, n.color, 14)
        card.addView(block, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Util.dp(this, 84)))

        val check = Util.text(this, "CHECK AIRTIME", 12f, n.textColor, true)
        check.gravity = Gravity.CENTER
        check.setPadding(0, Util.dp(this, 11), 0, Util.dp(this, 11))
        check.background = Util.roundBg(this, n.color, 12)
        check.setOnClickListener { checkAirtime(n) }
        card.addView(check, Kit.lp(this, 8))

        card.setOnClickListener {
            selected = n
            refreshStyle()
        }
        return card
    }

    private fun refreshStyle() {
        for (n in nets) {
            val card = cards[n.key] ?: continue
            val on = selected === n
            val bg = GradientDrawable()
            bg.setColor(AppTheme.card)
            bg.cornerRadius = 18f * resources.displayMetrics.density
            bg.setStroke(
                Util.dp(this, if (on) 3 else 1),
                if (on) AppTheme.brand else AppTheme.divider
            )
            card.background = bg
        }
        val s = selected
        status.text = if (s == null) "Tap a network to choose it."
        else "Network: ${s.name}. Recharge puts the code in the keypad. Press the green call button to finish."
    }

    @Suppress("DEPRECATION")
    private fun startScan() {
        startActivityForResult(Intent(this, ScanCardActivity::class.java), 41)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 41 && resultCode == RESULT_OK) {
            val pin = data?.getStringExtra("pin") ?: return
            pinField.setText(pin.chunked(4).joinToString(" "))
            Toast.makeText(this, "PIN read. Check the digits, choose your network and tap Recharge.", Toast.LENGTH_LONG).show()
        }
    }

    private fun recharge() {
        val n = selected
        if (n == null) {
            Toast.makeText(this, "Choose your network first", Toast.LENGTH_SHORT).show()
            return
        }
        val pin = pinField.text.toString().filter { it.isDigit() }
        if (pin.length < 8) {
            Toast.makeText(this, "Type or scan the card PIN first", Toast.LENGTH_SHORT).show()
            return
        }
        val code = rechargeCode(n).replace("PIN", pin)
        val i = Intent(this, MainActivity::class.java)
        i.putExtra("dial", code)
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(i)
        finish()
    }

    private fun checkAirtime(n: Net) {
        selected = n
        refreshStyle()
        val code = balanceCode(n)
        var sim: Util.Sim? = null
        for (s in Util.sims(this)) {
            if (n.match.any { s.label.lowercase().contains(it) }) {
                sim = s
                break
            }
        }
        if (sim != null) Util.call(this, code, sim.handle) else Util.startCall(this, null, code)
    }

    // ---------- Changing the codes ----------

    private fun codesMenu() {
        AlertDialog.Builder(this, AppTheme.dialogTheme())
            .setTitle("Recharge codes")
            .setItems(
                arrayOf(
                    "Edit codes for one network",
                    "Use the usual codes for all",
                    "Use the new national codes (*311*PIN# and *310#) for all"
                )
            ) { _, which ->
                when (which) {
                    0 -> editCodes()
                    1 -> {
                        for (n in nets) {
                            Prefs.putString(this, "rc_" + n.key, n.rechargeCode)
                            Prefs.putString(this, "bc_" + n.key, n.balanceCode)
                        }
                        Toast.makeText(this, "Usual codes restored", Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        for (n in nets) {
                            Prefs.putString(this, "rc_" + n.key, "*311*PIN#")
                            Prefs.putString(this, "bc_" + n.key, "*310#")
                        }
                        Toast.makeText(this, "National codes set", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun editCodes() {
        val n = selected
        if (n == null) {
            Toast.makeText(this, "Choose a network first", Toast.LENGTH_SHORT).show()
            return
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(Util.dp(this, 20), Util.dp(this, 8), Util.dp(this, 20), 0)
        val r = EditText(this)
        r.setText(rechargeCode(n))
        r.hint = "Recharge code, with PIN where the PIN goes"
        Util.styleField(this, r)
        val b = EditText(this)
        b.setText(balanceCode(n))
        b.hint = "Check airtime code"
        Util.styleField(this, b)
        box.addView(Util.text(this, "Recharge code (write PIN where the PIN goes)", 13f, AppTheme.muted))
        box.addView(r, Kit.lp(this, 4))
        box.addView(Util.text(this, "Check airtime code", 13f, AppTheme.muted), Kit.lp(this, 12))
        box.addView(b, Kit.lp(this, 4))
        AlertDialog.Builder(this, AppTheme.dialogTheme())
            .setTitle(n.name + " codes")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val rc = r.text.toString().trim()
                val bc = b.text.toString().trim()
                if (rc.contains("PIN") && bc.isNotEmpty()) {
                    Prefs.putString(this, "rc_" + n.key, rc)
                    Prefs.putString(this, "bc_" + n.key, bc)
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "The recharge code must contain the word PIN", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
