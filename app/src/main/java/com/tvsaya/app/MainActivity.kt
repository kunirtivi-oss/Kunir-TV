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
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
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
    private var percobaan = 0          // sudah berapa kali mencoba ulang
    private var paksaHls = false       // true = anggap alamatnya siaran HLS
    private val cobaUlang = Runnable { mulaiMemutar() }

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
        percobaan = 0
        paksaHls = false
        mulaiMemutar()
    }

    private fun mulaiMemutar() {
        val channel = channelAktif ?: return
        layarPemutar.removeCallbacks(cobaUlang)
        keterangan.text = getString(R.string.sedang_diputar, channel.nama)

        val media = MediaItem.Builder().setUri(channel.alamat)
        if (paksaHls) media.setMimeType(MimeTypes.APPLICATION_M3U8)
        pemutar?.apply {
            setMediaItem(media.build())
            prepare()
            play()
        }
    }

    // Dijalankan saat video gagal: coba perbaiki dulu, baru tampilkan pesan.
    private fun tanganiGagal(error: PlaybackException) {
        val kode = error.errorCode

        // Alamat tidak berakhiran .m3u8, jadi jenisnya salah dikenali. Coba sebagai HLS.
        val salahJenis = kode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            kode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
        if (salahJenis && !paksaHls) {
            paksaHls = true
            mulaiMemutar()
            return
        }

        // Gangguan sesaat: tunggu 2 detik lalu coba lagi, paling banyak 3 kali.
        val gangguanSesaat = kode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            kode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            kode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
        if (gangguanSesaat && percobaan < 3) {
            percobaan++
            keterangan.text = "Tersendat, mencoba lagi ($percobaan/3)..."
            layarPemutar.postDelayed(cobaUlang, 2000)
            return
        }

        val nama = channelAktif?.nama ?: "Channel"
        keterangan.text = "$nama gagal: ${penjelasan(error)} (kode $kode)"
    }

    private fun penjelasan(error: PlaybackException): String {
        val status = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> "alamatnya http, bukan https"
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "server menolak, status $status"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "server tidak bisa dihubungi"
            in 3000..3999 -> "format siaran tidak dikenali"
            in 4000..4999 -> "HP tidak mendukung format videonya"
            in 6000..6999 -> "siaran dilindungi DRM"
            else -> "penyebab lain"
        }
    }

    // Aplikasi terlihat di layar: siapkan pemutar.
    override fun onStart() {
        super.onStart()
        val baru = ExoPlayer.Builder(this).build()
        baru.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                tanganiGagal(error)
            }
        })
        pemutar = baru
        layarPemutar.player = baru
        channelAktif?.let { putar(it) }
    }

    // Aplikasi ditinggalkan: matikan pemutar supaya hemat baterai dan kuota.
    override fun onStop() {
        super.onStop()
        layarPemutar.removeCallbacks(cobaUlang)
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
