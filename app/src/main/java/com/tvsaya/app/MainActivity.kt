package com.tvsaya.app

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

// Satu channel terdiri dari nama dan alamat stream.
data class Channel(val nama: String, val alamat: String)

class MainActivity : Activity() {

    private lateinit var layarPemutar: PlayerView
    private lateinit var keterangan: TextView
    private lateinit var daftar: ListView

    private var pemutar: ExoPlayer? = null
    private var channelAktif: Channel? = null

    // Dijalankan sekali saat aplikasi dibuka.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layar_utama)

        // Layar HP tidak mati sendiri selama aplikasi terbuka.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        layarPemutar = findViewById(R.id.pemutar)
        keterangan = findViewById(R.id.keterangan)
        daftar = findViewById(R.id.daftar)

        tampilkanDaftarTersimpan()
        ambilDaftarTerbaru()
        aturUkuran(resources.configuration)
    }

    // Salinan daftar terakhir dari internet, disimpan di HP.
    private fun fileSimpanan() = File(filesDir, "channels.json")

    // Langkah 1: tampilkan daftar yang sudah ada di HP, jadi aplikasi langsung bisa dipakai.
    private fun tampilkanDaftarTersimpan() {
        try {
            val simpanan = fileSimpanan()
            val teks = if (simpanan.exists()) {
                simpanan.readText()
            } else {
                assets.open("channels.json").bufferedReader().use { it.readText() }
            }
            tampilkan(bacaChannel(teks))
        } catch (e: JSONException) {
            keterangan.setText(R.string.daftar_rusak)
        }
    }

    // Langkah 2: ambil daftar terbaru dari internet.
    // Dikerjakan di "thread" terpisah supaya layar tidak macet selama menunggu.
    private fun ambilDaftarTerbaru() {
        val alamat = getString(R.string.alamat_daftar)
        thread {
            try {
                val teks = unduh(alamat)
                val channels = bacaChannel(teks)
                fileSimpanan().writeText(teks)
                runOnUiThread {
                    tampilkan(channels)
                    if (channelAktif == null) keterangan.setText(R.string.daftar_terbaru)
                }
            } catch (e: IOException) {
                // Internet bermasalah atau alamat salah: tetap pakai daftar yang lama.
                beriTahu(R.string.gagal_ambil)
            } catch (e: JSONException) {
                // Isi file di internet salah tulis: tetap pakai daftar yang lama.
                beriTahu(R.string.daftar_rusak)
            }
        }
    }

    private fun beriTahu(pesan: Int) {
        runOnUiThread {
            if (channelAktif == null) keterangan.setText(pesan)
        }
    }

    private fun unduh(alamat: String): String {
        val koneksi = URL(alamat).openConnection() as HttpURLConnection
        koneksi.connectTimeout = 10_000
        koneksi.readTimeout = 10_000
        try {
            return koneksi.inputStream.bufferedReader().use { it.readText() }
        } finally {
            koneksi.disconnect()
        }
    }

    private fun tampilkan(channels: List<Channel>) {
        daftar.adapter = ArrayAdapter(this, R.layout.baris_channel, channels.map { it.nama })
        daftar.setOnItemClickListener { _, _, posisi, _ -> putar(channels[posisi]) }
    }

    // Mengubah teks JSON menjadi daftar channel.
    private fun bacaChannel(teks: String): List<Channel> {
        val data = JSONArray(teks)
        return List(data.length()) { i ->
            val isi = data.getJSONObject(i)
            Channel(isi.getString("nama"), isi.getString("alamat"))
        }
    }

    // Dijalankan saat sebuah channel diketuk.
    private fun putar(channel: Channel) {
        channelAktif = channel
        keterangan.text = getString(R.string.sedang_diputar, channel.nama)
        pemutar?.apply {
            setMediaItem(MediaItem.fromUri(channel.alamat))
            prepare()
            play()
        }
    }

    // Aplikasi terlihat di layar: siapkan pemutar.
    override fun onStart() {
        super.onStart()
        val baru = ExoPlayer.Builder(this).build()
        baru.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                keterangan.text = getString(R.string.gagal_putar, channelAktif?.nama ?: "Channel")
            }
        })
        pemutar = baru
        layarPemutar.player = baru
        channelAktif?.let { putar(it) }
    }

    // Aplikasi ditinggalkan: matikan pemutar supaya hemat baterai dan kuota.
    override fun onStop() {
        super.onStop()
        layarPemutar.player = null
        pemutar?.release()
        pemutar = null
    }

    // HP dimiringkan: video memenuhi layar. HP ditegakkan: daftar muncul lagi.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        aturUkuran(newConfig)
    }

    private fun aturUkuran(config: Configuration) {
        val miring = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val tinggi = if (miring) {
            LinearLayout.LayoutParams.MATCH_PARENT
        } else {
            (230 * resources.displayMetrics.density).toInt()
        }
        layarPemutar.layoutParams =
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tinggi)
        keterangan.visibility = if (miring) View.GONE else View.VISIBLE
        daftar.visibility = if (miring) View.GONE else View.VISIBLE
    }
}
