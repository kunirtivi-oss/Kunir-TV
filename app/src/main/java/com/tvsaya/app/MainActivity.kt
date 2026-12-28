package com.tvsaya.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.OrientationEventListener
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.dispose
import coil.load
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

// Satu channel punya nama, lalu salah satu: alamat stream atau siaran YouTube.
// Logo dan kategori boleh kosong.
data class Channel(
    val nama: String,
    val alamat: String,
    val youtube: String,
    val logo: String,
    val kategori: String
)

// Dua tombol kategori yang selalu ada.
private const val SEMUA = "Semua"
private const val FAVORIT = "★ Favorit"

class MainActivity : Activity() {

    private lateinit var layarPemutar: PlayerView
    private lateinit var layarYoutube: WebView
    private lateinit var keterangan: TextView
    private lateinit var daftar: ListView
    private lateinit var cari: EditText
    private lateinit var panel: View
    private lateinit var akar: View
    private lateinit var barisKategori: LinearLayout
    private lateinit var kosong: TextView

    private var tv = false             // true = Android TV, dikendalikan remote
    private var penuh = false          // true = video sedang memenuhi layar
    private var penuhDiTv = false
    private var pemantauPosisi: OrientationEventListener? = null

    private var semuaChannel = listOf<Channel>()
    private var channelTerlihat = listOf<Channel>()   // hasil saringan yang tampil di daftar
    private var kategoriDipilih = SEMUA
    private var favorit = setOf<String>()      // nama-nama channel favorit

    private var pemutar: ExoPlayer? = null
    private var channelAktif: Channel? = null
    private var percobaan = 0          // sudah berapa kali mencoba ulang
    private var paksaHls = false       // true = anggap alamatnya siaran HLS
    private val cobaUlang = Runnable { mulaiMemutar() }

    // Dijalankan sekali saat aplikasi dibuka.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tv = apakahTv()
        setContentView(if (tv) R.layout.layar_tv else R.layout.layar_utama)

        // Layar HP tidak mati sendiri selama aplikasi terbuka.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        layarPemutar = findViewById(R.id.pemutar)
        keterangan = findViewById(R.id.keterangan)
        daftar = findViewById(R.id.daftar)
        cari = findViewById(R.id.cari)
        panel = findViewById(R.id.panel)
        akar = findViewById(R.id.akar)
        findViewById<View?>(R.id.tombol_penuh)?.setOnClickListener { masukLayarPenuh() }
        if (tv) layarPemutar.useController = false
        barisKategori = findViewById(R.id.kategori)
        kosong = findViewById(R.id.kosong)
        daftar.emptyView = kosong

        favorit = catatan().getStringSet("favorit", null)?.toSet() ?: emptySet()
        siapkanPencarian()

        tampilkanPembuka()
        siapkanYoutube()
        tampilkanDaftarTersimpan()
        ambilDaftarTerbaru()
        ambilLogoTerbaru()
        cekVersiBaru()
        aturLayar()
        if (tv) daftar.requestFocus()
    }

    // ---------- Layar pembuka ----------

    private fun fileLogo() = File(filesDir, "logo-aplikasi.png")

    // Menutupi layar dengan logo selama 1,5 detik, lalu memudar.
    private fun tampilkanPembuka() {
        val pembuka = layoutInflater.inflate(R.layout.layar_pembuka, null)
        // Pakai logo terbaru dari internet kalau sudah pernah diunduh.
        BitmapFactory.decodeFile(fileLogo().path)?.let {
            pembuka.findViewById<ImageView>(R.id.logo_pembuka).setImageBitmap(it)
        }
        addContentView(
            pembuka,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        pembuka.postDelayed({
            pembuka.animate().alpha(0f).setDuration(300).withEndAction {
                (pembuka.parent as? ViewGroup)?.removeView(pembuka)
            }
        }, 1500)
    }

    // Mengunduh logo/logo-aplikasi.png dari repositori untuk dipakai saat aplikasi dibuka berikutnya.
    private fun ambilLogoTerbaru() {
        val alamat = "https://raw.githubusercontent.com/${getString(R.string.repositori)}/main/logo/logo-aplikasi.png"
        thread {
            try {
                val data = unduhData(alamat)
                // Simpan hanya kalau benar-benar gambar.
                if (BitmapFactory.decodeByteArray(data, 0, data.size) != null) fileLogo().writeBytes(data)
            } catch (e: IOException) {
                // Tidak apa-apa: tetap pakai logo yang ada.
            }
        }
    }

    // ---------- Pemberitahuan versi baru ----------

    private fun cekVersiBaru() {
        val rilis = "https://github.com/${getString(R.string.repositori)}/releases/latest/download"
        thread {
            try {
                val data = JSONObject(unduh("$rilis/versi.json"))
                val versiBaru = data.getString("versi")
                val versiSekarang = packageManager.getPackageInfo(packageName, 0).versionName ?: return@thread
                if (lebihBaru(versiBaru, versiSekarang)) {
                    runOnUiThread { tawarkanVersiBaru(versiBaru, data.optString("catatan"), "$rilis/kunir-tv.apk") }
                }
            } catch (e: IOException) {
                // Tidak ada internet atau belum ada rilis: coba lagi saat aplikasi dibuka berikutnya.
            } catch (e: JSONException) {
                // versi.json salah tulis: abaikan.
            }
        }
    }

    // Membandingkan angka demi angka, supaya 1.10.0 dianggap lebih baru dari 1.9.0.
    private fun lebihBaru(baru: String, sekarang: String): Boolean {
        val a = baru.split(".").map { it.toIntOrNull() ?: 0 }
        val b = sekarang.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val selisih = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (selisih != 0) return selisih > 0
        }
        return false
    }

    private fun tawarkanVersiBaru(versi: String, catatan: String, alamatApk: String) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle("Versi $versi tersedia")
            .setMessage(catatan)
            .setPositiveButton("Unduh") { _, _ -> bukaTautan(Uri.parse(alamatApk)) }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun bukaTautan(alamat: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, alamat))
        } catch (e: ActivityNotFoundException) {
            keterangan.text = "Tidak ada aplikasi untuk membuka tautan ini"
        }
    }

    // ---------- Daftar channel ----------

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
            tampilkan(bacaChannel(teks) + playlistTersimpan())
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
                ambilPlaylistTerbaru()
                val teks = unduh(alamat)
                val channels = bacaChannel(teks) + playlistTersimpan()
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

    // ---------- Playlist M3U (tambahan, boleh tidak ada) ----------

    private fun filePlaylist() = File(filesDir, "playlist.m3u")

    private fun playlistTersimpan(): List<Channel> {
        val file = filePlaylist()
        return if (file.exists()) bacaM3u(file.readText()) else emptyList()
    }

    // Mengambil playlist.m3u dari halaman depan repositori.
    private fun ambilPlaylistTerbaru() {
        try {
            val teks = unduh("https://raw.githubusercontent.com/${getString(R.string.repositori)}/main/playlist.m3u")
            if (teks.contains("#EXTM3U")) filePlaylist().writeText(teks)
        } catch (e: IOException) {
            // Belum ada playlist.m3u atau internet bermasalah: pakai yang tersimpan.
        }
    }

    // Mengubah teks M3U menjadi daftar channel.
    private fun bacaM3u(teks: String): List<Channel> {
        val hasil = mutableListOf<Channel>()
        var nama = ""
        var logo = ""
        var kategori = ""
        var terkunci = false

        for (barisAsli in teks.lines()) {
            val baris = barisAsli.trim()
            when {
                baris.startsWith("#EXTINF") -> {
                    // Nama channel ada setelah koma, sesudah tanda kutip terakhir.
                    nama = baris.substring(baris.lastIndexOf('"') + 1).substringAfter(',', "").trim()
                    logo = isiAtribut(baris, "tvg-logo")
                    kategori = isiAtribut(baris, "group-title")
                }
                // Siaran berkunci DRM tidak didukung, jadi dilewati.
                baris.startsWith("#KODIPROP") && baris.contains("license") -> terkunci = true
                baris.isEmpty() || baris.startsWith("#") -> Unit
                else -> {
                    if (!terkunci && nama.isNotEmpty() && baris.startsWith("http")) {
                        val youtube = baris.contains("youtube.com/") || baris.contains("youtu.be/")
                        hasil += Channel(
                            nama = nama,
                            alamat = if (youtube) "" else baris,
                            youtube = if (youtube) baris else "",
                            logo = logo,
                            kategori = kategori
                        )
                    }
                    nama = ""
                    logo = ""
                    kategori = ""
                    terkunci = false
                }
            }
        }
        return hasil
    }

    private fun isiAtribut(baris: String, atribut: String) =
        Regex("$atribut=\"([^\"]*)\"").find(baris)?.groupValues?.get(1)?.trim() ?: ""

    private fun beriTahu(pesan: Int) {
        runOnUiThread {
            if (channelAktif == null) keterangan.setText(pesan)
        }
    }

    private fun unduh(alamat: String) = String(unduhData(alamat), Charsets.UTF_8)

    private fun unduhData(alamat: String): ByteArray {
        val koneksi = URL(alamat).openConnection() as HttpURLConnection
        koneksi.connectTimeout = 10_000
        koneksi.readTimeout = 10_000
        try {
            return koneksi.inputStream.use { it.readBytes() }
        } finally {
            koneksi.disconnect()
        }
    }

    private fun tampilkan(channels: List<Channel>) {
        semuaChannel = channels
        tampilkanKategori()
        perbaruiDaftar()
    }

    // Membuat tombol dari semua kategori yang tertulis di channels.json.
    private fun tampilkanKategori(sorotPilihan: Boolean = false) {
        val dariDaftar = semuaChannel.map { it.kategori }.filter { it.isNotEmpty() }.distinct()
        val semuaKategori = listOf(SEMUA, FAVORIT) + dariDaftar
        if (kategoriDipilih !in semuaKategori) kategoriDipilih = SEMUA

        barisKategori.removeAllViews()
        for (nama in semuaKategori) {
            val tombol = layoutInflater.inflate(R.layout.tombol_kategori, barisKategori, false) as TextView
            val dipilih = nama == kategoriDipilih
            tombol.text = nama
            tombol.isSelected = dipilih
            tombol.setTextColor(getColor(if (dipilih) R.color.latar else R.color.teks))
            tombol.setOnClickListener {
                kategoriDipilih = nama
                tampilkanKategori(sorotPilihan = tv)
                perbaruiDaftar()
            }
            barisKategori.addView(tombol)
            if (dipilih && sorotPilihan) tombol.requestFocus()
        }
    }

    private fun cocokKategori(channel: Channel) = when (kategoriDipilih) {
        SEMUA -> true
        FAVORIT -> channel.nama in favorit
        else -> channel.kategori == kategoriDipilih
    }

    // Menyaring sesuai kategori dan kotak pencarian, lalu menaruh favorit di atas.
    private fun perbaruiDaftar() {
        val kata = cari.text.toString().trim()
        val terlihat = semuaChannel
            .filter { cocokKategori(it) && it.nama.contains(kata, ignoreCase = true) }
            .sortedByDescending { it.nama in favorit }

        channelTerlihat = terlihat
        daftar.adapter = BarisChannel(terlihat)
        kosong.text = if (kategoriDipilih == FAVORIT && kata.isEmpty()) {
            "Belum ada favorit. Tekan lama sebuah channel untuk menambahkannya."
        } else {
            "Channel tidak ditemukan"
        }

        // Ketuk = putar. Tekan lama = tambah atau hapus favorit.
        daftar.setOnItemClickListener { _, _, posisi, _ ->
            tutupKeyboard()
            putar(terlihat[posisi])
            if (tv) masukLayarPenuh()
        }
        daftar.setOnItemLongClickListener { _, _, posisi, _ ->
            ubahFavorit(terlihat[posisi].nama)
            true
        }
    }

    // Mengisi satu baris daftar: logo (atau huruf awal) dan nama.
    private inner class BarisChannel(isi: List<Channel>) :
        ArrayAdapter<Channel>(this@MainActivity, R.layout.baris_channel, R.id.nama, isi) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val baris = super.getView(position, convertView, parent)
            val channel = getItem(position) ?: return baris
            val nama = baris.findViewById<TextView>(R.id.nama)
            val huruf = baris.findViewById<TextView>(R.id.huruf)
            val logo = baris.findViewById<ImageView>(R.id.logo)

            nama.text = if (channel.nama in favorit) "★ ${channel.nama}" else channel.nama
            huruf.text = channel.nama.take(1).uppercase()
            huruf.visibility = View.VISIBLE

            // Hentikan logo lama, karena baris dipakai ulang saat daftar digulir.
            logo.dispose()
            logo.setImageDrawable(null)
            if (channel.logo.isNotEmpty()) {
                logo.load(channel.logo) {
                    listener(onSuccess = { _, _ -> huruf.visibility = View.GONE })
                }
            }
            return baris
        }
    }

    private fun siapkanPencarian() {
        cari.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = perbaruiDaftar()
        })
    }

    private fun tutupKeyboard() {
        val keyboard = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(cari.windowToken, 0)
        cari.clearFocus()
    }

    // Catatan kecil di HP yang tidak hilang saat aplikasi ditutup.
    private fun catatan() = getSharedPreferences("catatan", MODE_PRIVATE)

    private fun ubahFavorit(nama: String) {
        favorit = if (nama in favorit) favorit - nama else favorit + nama
        catatan().edit().putStringSet("favorit", favorit).apply()
        perbaruiDaftar()
    }

    // Mengubah teks JSON menjadi daftar channel.
    private fun bacaChannel(teks: String): List<Channel> {
        val data = JSONArray(teks)
        return List(data.length()) { i ->
            val isi = data.getJSONObject(i)
            val youtube = isi.optString("youtube")
            // "alamat" wajib ada, kecuali untuk channel YouTube.
            val alamat = if (youtube.isEmpty()) isi.getString("alamat") else ""
            Channel(
                nama = isi.getString("nama"),
                alamat = alamat,
                youtube = youtube,
                logo = isi.optString("logo"),
                kategori = isi.optString("kategori").trim()
            )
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

        if (channel.youtube.isNotEmpty()) {
            pemutar?.stop()
            layarPemutar.visibility = View.GONE
            layarYoutube.visibility = View.VISIBLE
            putarYoutube(channel.youtube)
            return
        }
        kosongkanYoutube()
        layarYoutube.visibility = View.GONE
        layarPemutar.visibility = View.VISIBLE

        val media = MediaItem.Builder().setUri(channel.alamat)
        if (paksaHls) media.setMimeType(MimeTypes.APPLICATION_M3U8)
        pemutar?.apply {
            setMediaItem(media.build())
            prepare()
            play()
        }
    }

    // Menyiapkan tempat untuk pemutar resmi YouTube, tepat di bawah pemutar biasa.
    @SuppressLint("SetJavaScriptEnabled")
    private fun siapkanYoutube() {
        layarYoutube = WebView(this)
        layarYoutube.setBackgroundColor(Color.BLACK)
        layarYoutube.settings.javaScriptEnabled = true
        layarYoutube.settings.mediaPlaybackRequiresUserGesture = false
        layarYoutube.webViewClient = object : WebViewClient() {
            // Tautan seperti "Tonton di YouTube" dibuka di aplikasi YouTube atau browser.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                bukaTautan(request.url)
                return true
            }
        }
        // Di TV, tombol remote diurus oleh dispatchKeyEvent, bukan oleh halaman YouTube.
        if (tv) layarYoutube.isFocusable = false
        layarYoutube.visibility = View.GONE
        (layarPemutar.parent as LinearLayout).addView(layarYoutube, 1)
    }

    private fun putarYoutube(isi: String) {
        // Boleh berupa ID saja atau tautan lengkap. Yang diambil hanya ID-nya.
        val dariTautan = Regex("(?:[?&]v=|youtu\\.be/|/live/|/embed/|/channel/)([A-Za-z0-9_-]+)").find(isi)
        val id = dariTautan?.groupValues?.get(1) ?: isi.trim()
        if (!Regex("[A-Za-z0-9_-]+").matches(id)) {
            kosongkanYoutube()
            keterangan.text = "ID YouTube salah tulis. Periksa channels.json."
            return
        }

        // ID berawalan UC (24 huruf) = channel: putar siaran langsungnya. Selain itu = satu video.
        val sumber = if (id.startsWith("UC") && id.length == 24) {
            "https://www.youtube.com/embed/live_stream?channel=$id&autoplay=1"
        } else {
            "https://www.youtube.com/embed/$id?autoplay=1"
        }
        val halaman = """
            <html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head>
            <body style="margin:0;background:#000">
            <iframe src="$sumber&playsinline=1&fs=0" style="border:0;width:100vw;height:100vh"
                referrerpolicy="strict-origin-when-cross-origin"
                allow="autoplay; encrypted-media"></iframe>
            </body></html>
        """.trimIndent()
        // YouTube mewajibkan aplikasi memperkenalkan diri lewat alamat ini.
        layarYoutube.loadDataWithBaseURL("https://$packageName", halaman, "text/html", "utf-8", null)
    }

    private fun kosongkanYoutube() {
        layarYoutube.loadUrl("about:blank")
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
            beriPesan("Tersendat, mencoba lagi ($percobaan/3)...")
            layarPemutar.postDelayed(cobaUlang, 2000)
            return
        }

        val nama = channelAktif?.nama ?: "Channel"
        beriPesan("$nama gagal: ${penjelasan(error)} (kode $kode)")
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
        kosongkanYoutube()
        layarPemutar.player = null
        pemutar?.release()
        pemutar = null
    }

    override fun onDestroy() {
        pemantauPosisi?.disable()
        layarYoutube.destroy()
        super.onDestroy()
    }

    // ---------- Layar penuh ----------

    // HP dimiringkan: video memenuhi layar. HP ditegakkan: daftar muncul lagi.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        aturLayar()
    }

    private fun aturLayar() {
        val miring = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        penuh = if (tv) penuhDiTv else miring

        val dp = resources.displayMetrics.density
        val tinggi = when {
            penuh -> LinearLayout.LayoutParams.MATCH_PARENT
            tv -> (300 * dp).toInt()
            else -> (230 * dp).toInt()
        }
        layarPemutar.layoutParams =
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tinggi)
        layarYoutube.layoutParams =
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tinggi)
        panel.visibility = if (penuh) View.GONE else View.VISIBLE

        // Tepi layar TV sering terpotong, jadi daftar diberi jarak dari pinggir.
        val jarak = if (tv && !penuh) (28 * dp).toInt() else 0
        akar.setPadding(jarak, jarak, jarak, jarak)
        aturBilahSistem()
    }

    // Menyembunyikan jam, baterai, dan tombol navigasi selama layar penuh.
    @Suppress("DEPRECATION")
    private fun aturBilahSistem() {
        window.decorView.systemUiVisibility = if (penuh) {
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        } else {
            View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) aturBilahSistem()
    }

    private fun masukLayarPenuh() {
        if (tv) {
            penuhDiTv = true
            aturLayar()
        } else {
            tutupKeyboard()
            pemantauPosisi?.disable()
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun keluarLayarPenuh() {
        if (tv) {
            penuhDiTv = false
            aturLayar()
            daftar.requestFocus()
            val posisi = channelTerlihat.indexOf(channelAktif)
            if (posisi >= 0) daftar.setSelection(posisi)
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            tungguHpTegak()
        }
    }

    // Setelah HP benar-benar dipegang tegak, putar otomatis diaktifkan lagi.
    private fun tungguHpTegak() {
        pemantauPosisi?.disable()
        val pemantau = object : OrientationEventListener(this) {
            override fun onOrientationChanged(derajat: Int) {
                if (derajat in 0..20 || derajat in 340..359) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    disable()
                }
            }
        }
        pemantauPosisi = pemantau
        pemantau.enable()
    }

    // Tombol Kembali: keluar dari layar penuh dulu, baru keluar dari aplikasi.
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (penuh) keluarLayarPenuh() else super.onBackPressed()
    }

    private fun beriPesan(pesan: String) {
        keterangan.text = pesan
        // Saat layar penuh, tulisan keterangan tidak terlihat.
        if (penuh) Toast.makeText(this, pesan, Toast.LENGTH_LONG).show()
    }

    // ---------- Android TV ----------

    private fun apakahTv() =
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

    // Tombol remote saat menonton layar penuh:
    // atas/bawah = ganti channel, OK = kembali ke daftar.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!tv || !penuh) return super.dispatchKeyEvent(event)
        val baruDitekan = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> if (baruDitekan) pindahChannel(-1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> if (baruDitekan) pindahChannel(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                if (event.action == KeyEvent.ACTION_UP) keluarLayarPenuh()
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (baruDitekan) {
                pemutar?.let { if (it.isPlaying) it.pause() else it.play() }
            }
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }

    private fun pindahChannel(langkah: Int) {
        if (channelTerlihat.isEmpty()) return
        val sekarang = channelTerlihat.indexOf(channelAktif)
        val tujuan = if (sekarang < 0) 0 else (sekarang + langkah).mod(channelTerlihat.size)
        val channel = channelTerlihat[tujuan]
        putar(channel)
        // Pemutar YouTube tidak boleh ditutupi tulisan apa pun.
        if (channel.youtube.isEmpty()) Toast.makeText(this, channel.nama, Toast.LENGTH_SHORT).show()
    }
}
