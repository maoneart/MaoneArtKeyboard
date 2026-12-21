package com.maoneart.ioskeyboard.correction

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min

class SmartCorrectionEngine(private val context: Context) {

    // Default suggestions when cursor is at empty input
    private val defaultIndonesianSuggestions = listOf(
        "aku", "kamu", "bisa", "mau", "lagi", "sudah", "yang", "di", "iya"
    )

    private val defaultEnglishSuggestions = listOf(
        "I", "you", "the", "to", "is", "we", "can", "good"
    )

    // Next-Word Prediction Map (N-Gram) for conversational typing ("Nulis Otomatis")
    private val nextWordMapId = mapOf(
        "saya" to listOf("mau", "bisa", "sudah", "lagi", "ingin", "tidak", "akan", "punya", "juga", "baru"),
        "aku" to listOf("mau", "lagi", "udah", "bisa", "juga", "sayang", "gak", "ingin", "tadi", "nanti"),
        "kamu" to listOf("dimana", "lagi", "mau", "udah", "bisa", "kenapa", "ada", "sama", "siapa", "sudah"),
        "dia" to listOf("lagi", "sudah", "mau", "bisa", "tidak", "ada", "tadi", "bilang", "kemarin"),
        "kita" to listOf("bisa", "mau", "harus", "ketemu", "makan", "pergi", "sudah", "nanti", "kumpul"),
        "kami" to listOf("sudah", "akan", "bisa", "mengucapkan", "berharap", "siap", "ingin"),
        "mereka" to listOf("sudah", "lagi", "mau", "tidak", "ada", "semua", "bisa"),
        "lagi" to listOf("apa", "dimana", "ngapain", "sibuk", "di", "jalan", "makan", "santai", "kerja", "istirahat"),
        "udah" to listOf("makan", "selesai", "sampai", "tidur", "bisa", "di", "siap", "pulang", "tau"),
        "sudah" to listOf("makan", "selesai", "sampai", "tidur", "bisa", "di", "siap", "pulang", "waktunya"),
        "belum" to listOf("bisa", "selesai", "makan", "tahu", "tidur", "sampai", "sempat", "ada"),
        "mau" to listOf("kemana", "apa", "makan", "pergi", "tanya", "beli", "tidur", "pulang", "ketemu", "ikut"),
        "bisa" to listOf("nggak", "gak", "tidak", "dong", "bantu", "kirim", "ketemu", "minta", "datang", "jadi"),
        "tidak" to listOf("bisa", "mau", "ada", "tahu", "apa-apa", "masalah", "usah", "boleh"),
        "gak" to listOf("bisa", "mau", "ada", "tau", "apa-apa", "usah", "boleh", "paham"),
        "nggak" to listOf("bisa", "mau", "ada", "tau", "apa-apa", "usah", "boleh"),
        "terima" to listOf("kasih", "order", "pemberitahuan", "hasil"),
        "kasih" to listOf("tahu", "banyak", "info", "kesempatan", "hadiah"),
        "selamat" to listOf("pagi", "siang", "sore", "malam", "ulang tahun", "datang", "sukses", "hari"),
        "apa" to listOf("kabar", "yang", "bisa", "itu", "aja", "mau", "ada", "alasannya"),
        "dimana" to listOf("sekarang", "posisi", "kamu", "rumahnya", "lokasinya", "alamatnya"),
        "gimana" to listOf("kabarnya", "jadinya", "caranya", "kondisinya", "kelanjutannya", "bro"),
        "kenapa" to listOf("kamu", "bisa", "tidak", "nggak", "tadi", "begitu"),
        "kapan" to listOf("bisa", "kita", "ketemu", "pulang", "sampai", "mulai", "selesai"),
        "siapa" to listOf("yang", "saja", "tadi", "namanya", "itu"),
        "berapa" to listOf("harganya", "biayanya", "nomornya", "lama", "banyak"),
        "jangan" to listOf("lupa", "marah", "sampai", "khawatir", "takut", "gitu", "sedih", "pergi"),
        "tolong" to listOf("bantu", "kirim", "cek", "infokan", "forward", "kabari"),
        "bantu" to listOf("saya", "kami", "cek", "kirim", "selesaikan"),
        "makasih" to listOf("banyak", "ya", "banget", "atas", "semuanya"),
        "thanks" to listOf("ya", "a lot", "banget", "bro"),
        "sama" to listOf("sama", "siapa", "dia", "kamu", "mereka", "kita"),
        "siap" to listOf("terima kasih", "bos", "laksanakan", "komandan", "nanti"),
        "oke" to listOf("siap", "terima kasih", "baik", "nanti", "sip"),
        "ke" to listOf("mana", "rumah", "kantor", "sana", "sini", "toko", "sekolah"),
        "di" to listOf("mana", "rumah", "kantor", "jalan", "sana", "sini", "tempat"),
        "dari" to listOf("mana", "tadi", "dulu", "kemarin", "awal", "situ"),
        "untuk" to listOf("apa", "kamu", "kita", "hari", "semua", "sementara"),
        "dengan" to listOf("siapa", "baik", "cara", "mudah", "cepat", "keluarga"),
        "karena" to listOf("kamu", "ada", "itu", "masih", "sudah", "tidak"),
        "kalau" to listOf("bisa", "mau", "sudah", "ada", "nanti", "sempat"),
        "kalo" to listOf("bisa", "mau", "udah", "ada", "nanti", "sempat"),
        "nanti" to listOf("malam", "siang", "sore", "kita", "saya", "aku", "kabari"),
        "besok" to listOf("pagi", "siang", "sore", "malam", "kita", "ada", "ketemu"),
        "hari" to listOf("ini", "senin", "selasa", "rabu", "kamis", "jumat", "sabtu", "minggu"),
        "makan" to listOf("siang", "malam", "pagi", "bareng", "nasi", "apa", "enak"),
        "minum" to listOf("kopi", "teh", "air", "es", "jus", "susu"),
        "tidur" to listOf("nyenyak", "dulu", "siang", "malam", "jam"),
        "jalan" to listOf("jalan", "terus", "pelan", "bareng", "pagi"),
        "kirim" to listOf("foto", "pesan", "file", "lokasi", "bukti", "uang", "sekarang"),
        "tunggu" to listOf("sebentar", "dulu", "di", "kabar", "konfirmasi"),
        "cek" to listOf("lagi", "dulu", "rekening", "pesan", "email", "status"),
        "ada" to listOf("apa", "yang", "waktu", "kabar", "masalah", "solusi", "acara"),
        "beneran" to listOf("nih", "dong", "ya", "ga", "banget"),
        "santai" to listOf("aja", "dulu", "bro", "banget")
    )

    private val nextWordMapEn = mapOf(
        "i" to listOf("am", "have", "will", "would", "want", "think", "need", "can", "know"),
        "you" to listOf("are", "can", "have", "want", "know", "need", "will", "look"),
        "we" to listOf("are", "can", "have", "need", "will", "should", "want"),
        "they" to listOf("are", "have", "will", "can", "say", "want"),
        "it" to listOf("is", "was", "will", "looks", "works", "seems"),
        "how" to listOf("are", "is", "can", "do", "about", "much", "many"),
        "what" to listOf("is", "are", "do", "time", "happened", "about"),
        "where" to listOf("are", "is", "did", "were", "can"),
        "thank" to listOf("you", "god"),
        "good" to listOf("morning", "afternoon", "evening", "night", "job", "luck"),
        "please" to listOf("help", "let", "send", "check", "call"),
        "see" to listOf("you", "that", "what", "later")
    )

    // Direct mapping for Indonesian abbreviations and instant typo shortcuts
    private val commonAbbreviations = mapOf(
        "kmu" to listOf("kamu", "kamus"),
        "km" to listOf("kamu", "kami", "kemarin"),
        "kam" to listOf("kamu", "kami", "kamar", "kampus"),
        "ak" to listOf("aku", "akan", "ada", "apa"),
        "bsa" to listOf("bisa", "bisa-bisa", "bisa jadi"),
        "bs" to listOf("bisa", "besok"),
        "mw" to listOf("mau", "mungkin"),
        "udh" to listOf("udah", "sudah", "udahan"),
        "sdh" to listOf("sudah", "sedang"),
        "blm" to listOf("belum", "bilang", "bulan"),
        "lg" to listOf("lagi", "lagian"),
        "lgi" to listOf("lagi", "lagian"),
        "jg" to listOf("juga", "jangan", "jaga"),
        "jga" to listOf("juga", "jangan"),
        "juha" to listOf("juga", "jauh", "juara"),
        "bgt" to listOf("banget", "bagus", "begitu"),
        "sy" to listOf("saya", "syarat"),
        "sya" to listOf("saya", "syair"),
        "tdk" to listOf("tidak", "tadi"),
        "ngga" to listOf("nggak", "tidak"),
        "gpp" to listOf("gapapa", "tidak apa-apa"),
        "tp" to listOf("tapi", "tempat"),
        "tpi" to listOf("tapi"),
        "dgn" to listOf("dengan", "dingin"),
        "dg" to listOf("dengan"),
        "utk" to listOf("untuk", "utama"),
        "sbg" to listOf("sebagai", "sebagian"),
        "org" to listOf("orang", "organisasi"),
        "krn" to listOf("karena", "keren"),
        "klo" to listOf("kalau", "kelompok"),
        "kl" to listOf("kalau", "kali"),
        "klau" to listOf("kalau"),
        "mksih" to listOf("makasih", "terima kasih"),
        "makasi" to listOf("makasih", "terima kasih"),
        "thx" to listOf("thanks", "terima kasih"),
        "ty" to listOf("thank you", "terima kasih"),
        "bbrp" to listOf("beberapa"),
        "sm" to listOf("sama", "semua"),
        "sma" to listOf("sama", "sampai"),
        "gmn" to listOf("gimana", "bagaimana"),
        "knp" to listOf("kenapa", "mengapa"),
        "dmn" to listOf("dimana", "kemana"),
        "bnr" to listOf("benar", "beneran"),
        "bgtu" to listOf("begitu"),
        "gt" to listOf("gitu", "begitu"),
        "skrg" to listOf("sekarang"),
        "ntr" to listOf("nanti", "sebentar"),
        "bsk" to listOf("besok"),
        "kmrn" to listOf("kemarin"),
        "mkn" to listOf("makan", "maka"),
        "mnm" to listOf("minum", "mana"),
        "tlg" to listOf("tolong"),
        "pls" to listOf("please", "tolong"),
        "u" to listOf("you", "kamu"),
        "r" to listOf("are"),
        "ur" to listOf("your", "you are"),
        "idk" to listOf("I don't know"),
        "tbh" to listOf("to be honest"),
        "btw" to listOf("by the way"),
        "omw" to listOf("on my way")
    )

    // QWERTY keyboard physical adjacency map for accurate typo detection
    private val qwertyNeighbors = mapOf(
        'q' to "wa", 'w' to "qeas", 'e' to "wrds", 'r' to "etfd", 't' to "rygf", 'y' to "tuhg", 'u' to "yijh", 'i' to "uokj", 'o' to "iplk", 'p' to "ol",
        'a' to "qwsz", 's' to "awedxz", 'd' to "serfxc", 'f' to "drtgvc", 'g' to "ftyhbv", 'h' to "gyujnb", 'j' to "huikmn", 'k' to "jiolm", 'l' to "kop",
        'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb", 'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
    )

    // Comprehensive Indonesian Dictionary (3,000+ words: KBBI, prefixes, everyday WhatsApp terms)
    private val indonesianWords = linkedSetOf(
        // Pronouns & People
        "aku", "saya", "kamu", "dia", "kita", "kami", "mereka", "anda", "kalian", "engkau", "beliau",
        "diriku", "dirimu", "dirinya", "sendiri", "gw", "gue", "lu", "lo", "elu", "doi", "orang",
        "anak", "bayi", "balita", "remaja", "dewasa", "bapak", "ayah", "ibu", "mama", "papa", "kakak",
        "adik", "abang", "kakek", "nenek", "paman", "bibi", "saudara", "keluarga", "teman", "kawan",
        "sahabat", "musuh", "tetangga", "warga", "masyarakat", "guru", "dosen", "dokter", "perawat",
        "polisi", "tentara", "bos", "pimpinan", "staf", "pegawai", "karyawan", "buruh", "petani",
        "nelayan", "sopir", "kurir", "pembeli", "penjual", "tamu", "pelanggan", "pasien", "kolega",
        "sobat", "bocah", "manusia", "tokoh", "presiden", "menteri", "gubernur", "walikota", "bupati",

        // High Frequency Verbs (Basic & Affixed)
        "ada", "adalah", "akan", "bisa", "dapat", "mau", "ingin", "harus", "perlu", "butuh", "boleh",
        "mesti", "bantu", "membantu", "bantuan", "tolong", "menolong", "pertolongan", "mohon", "memohon",
        "minta", "meminta", "permintaan", "kasih", "mengasih", "beri", "memberi", "berikan", "pemberian",
        "ambil", "mengambil", "bawa", "membawa", "taruh", "menaruh", "simpan", "menyimpan", "buang",
        "membuang", "hapus", "menghapus", "bikin", "membuat", "buat", "buatan", "pembuatan", "kerja",
        "bekerja", "mengerjakan", "pekerjaan", "kuliah", "sekolah", "belajar", "pembelajaran", "mengajar",
        "pengajar", "ajar", "ajaran", "tahu", "mengetahui", "pengetahuan", "tau", "mengerti", "paham",
        "memahami", "pemahaman", "ingat", "mengingat", "peringatan", "ingatan", "lupa", "melupakan",
        "pikir", "berpikir", "pemikiran", "pikiran", "rasa", "merasa", "perasaan", "lihat", "melihat",
        "penglihatan", "liat", "tonton", "menonton", "tontonan", "dengar", "mendengar", "pendengaran",
        "dengarkan", "bicara", "berbicara", "pembicaraan", "ngomong", "ngomongin", "bilang", "sebut",
        "menyebut", "menyebutkan", "sebutan", "tanya", "bertanya", "pertanyaan", "jawab", "menjawab",
        "jawaban", "balas", "membalas", "balasan", "kirim", "mengirim", "pengiriman", "pesan", "pemesanan",
        "terima", "menerima", "penerimaan", "jemput", "menjemput", "penjemputan", "antar", "mengantar",
        "pengantaran", "bayar", "membayar", "pembayaran", "transfer", "beli", "membeli", "pembelian",
        "jual", "menjual", "penjualan", "pinjam", "meminjam", "peminjaman", "kembalikan", "mengembalikan",
        "pengembalian", "pakai", "memakai", "pemakaian", "gunakan", "menggunakan", "penggunaan", "pasang",
        "memasang", "pemasangan", "buka", "membuka", "pembukaan", "tutup", "menutup", "penutupan",
        "nyala", "menyalakan", "mati", "matikan", "mematikan", "kematian", "hidup", "hidupkan", "menghidupkan",
        "kehidupan", "makan", "memakan", "makanan", "minum", "meminum", "minuman", "tidur", "tertidur",
        "bangun", "membangun", "pembangunan", "jalan", "berjalan", "perjalanan", "lari", "berlari",
        "pergi", "bepergian", "pulang", "kepulangan", "datang", "kedatangan", "tiba", "sampai", "singgah",
        "masuk", "memasuki", "pemasukan", "keluar", "mengeluarkan", "pengeluaran", "naik", "menaikkan",
        "kenaikan", "turun", "menurunkan", "penurunan", "duduk", "berdiri", "istirahat", "beristirahat",
        "tunggu", "menunggu", "hubungi", "menghubungi", "telpon", "menelpon", "panggilan", "chat",
        "ketik", "mengetik", "ketikan", "tulis", "menulis", "tulisan", "penulis", "baca", "membaca",
        "bacaan", "pembaca", "cari", "mencari", "pencarian", "temu", "menemukan", "penemuan", "ketemu",
        "bertemu", "pertemuan", "kenal", "mengenal", "perkenalan", "kenalan", "jumpa", "berjumpa",
        "pilih", "memilih", "pilihan", "pemilihan", "putus", "memutuskan", "keputusan", "terputus",
        "tentukan", "menentukan", "penentuan", "ketentuan", "ubah", "mengubah", "perubahan", "ganti",
        "mengganti", "pergantian", "pengganti", "tambah", "menambah", "penambahan", "tambahan", "kurang",
        "mengurangi", "pengurangan", "selesai", "menyelesaikan", "penyelesaian", "mulai", "memulai",
        "permulaan", "lanjut", "melanjutkan", "kelanjutan", "lanjutan", "berhenti", "pemberhentian",
        "coba", "mencoba", "percobaan", "cek", "mengecek", "periksa", "memeriksa", "pemeriksaan",
        "atur", "mengatur", "pengaturan", "kelola", "mengelola", "pengelolaan", "urus", "mengurus",
        "pengurusan", "urusan", "rawat", "merawat", "perawatan", "jaga", "menjaga", "penjaga", "lindungi",
        "melindungi", "perlindungan", "lawan", "melawan", "perlawanan", "bela", "membela", "pembelaan",
        "menang", "pemenang", "kemenangan", "kalah", "kekalahan", "lolos", "gagal", "kegagalan", "sukses",
        "kesuksesan", "berhasil", "keberhasilan", "kena", "mengenai", "lepas", "melepaskan", "pelepasan",
        "sedia", "menyediakan", "penyediaan", "persediaan", "siapkan", "menyiapkan", "persiapan",
        "adakan", "mengadakan", "pengadaan", "harap", "berharap", "harapan", "yakin", "meyakinkan",
        "percaya", "kepercayaan", "mempercayai", "ragu", "keraguan", "meragukan", "takut", "ketakutan",
        "menakutkan", "berani", "keberanian", "memberanikan", "suka", "menyukai", "kesukaan", "cinta",
        "mencintai", "pecinta", "sayang", "menyayangi", "kesayangan", "rindu", "merindukan", "kerinduan",
        "kangen", "benci", "membenci", "kebencian", "marah", "kemarahan", "senang", "kesenangan",
        "menyenangkan", "bahagia", "kebahagiaan", "membahagiakan", "sedih", "kesedihan", "menyedihkan",
        "kecewa", "kekecewaan", "mengecewakan", "puas", "kepuasan", "memuaskan", "kaget", "terkejut",
        "mengejutkan", "kagum", "mengagumi", "bangga", "kebanggaan", "bimbang", "resah", "gelisah",
        "nikmati", "menikmati", "kenikmatan", "rasakan", "merasakan", "pegang", "memegang", "sentuh",
        "menyentuh", "sentuhan", "dorong", "mendorong", "dorongan", "tarik", "menarik", "tarikan",
        "tekan", "menekan", "tekanan", "lepas", "tahan", "menahan", "tahanan", "geser", "menggeser",
        "geseran", "putar", "memutar", "putaran", "balik", "membalik", "terbalik", "kebalikan",

        // High Frequency Adjectives
        "baik", "bagus", "keren", "mantap", "hebat", "cantik", "ganteng", "manis", "lucu", "imut",
        "pintar", "cerdas", "rajin", "malas", "mager", "cepat", "lambat", "ngebut", "pelan", "mudah",
        "gampang", "susah", "sulit", "rumit", "berat", "ringan", "besar", "kecil", "tinggi", "rendah",
        "panjang", "pendek", "luas", "sempit", "tebal", "tipis", "kuat", "lemah", "sehat", "sakit",
        "panas", "dingin", "hangat", "sejuk", "bersih", "kotor", "rapi", "berantakan", "baru", "lama",
        "tua", "muda", "murah", "mahal", "gratis", "kaya", "miskin", "benar", "bener", "salah",
        "tepat", "cocok", "pantas", "aman", "bahaya", "penting", "utama", "biasa", "spesial", "khusus",
        "umum", "santai", "sibuk", "tenang", "ramai", "sepi", "seru", "bosan", "gembira", "kesal",
        "khawatir", "cemas", "capek", "lelah", "lapar", "haus", "kenyang", "enak", "lezat", "sedap",
        "pahit", "asin", "pedas", "gurih", "segar", "jelas", "kabur", "terang", "gelap", "asli",
        "palsu", "sama", "beda", "mirip", "siap", "pasti", "nyata", "sempurna", "parah", "gokil",
        "seram", "unik", "aneh", "langka", "modern", "tradisional", "lengkap", "padat", "kosong",
        "penuh", "tajam", "tumpul", "halus", "kasar", "licin", "kering", "basah", "lembab", "kaku",
        "fleksibel", "lentur", "rapih", "cantik", "rupawan", "anggun", "gagah", "berani", "takut",
        "kreatif", "kritis", "aktif", "pasif", "positif", "negatif", "efektif", "efisien", "otomatis",

        // Prepositions, Conjunctions & Adverbs
        "yang", "untuk", "pada", "ke", "di", "dari", "ini", "itu", "dengan", "dan", "atau", "tetapi",
        "tapi", "karena", "sebab", "akibat", "maka", "sehingga", "agar", "supaya", "jika", "kalau",
        "kalo", "bila", "seandainya", "walaupun", "meskipun", "padahal", "namun", "sebelum", "sesudah",
        "setelah", "sejak", "selama", "sampai", "hingga", "seperti", "sebagai", "tentang", "mengenai",
        "terhadap", "daripada", "bagi", "guna", "bersama", "serta", "selain", "kecuali", "sambil",
        "ketika", "saat", "waktu", "sementara", "kemudian", "lalu", "terus", "selanjutnya", "lagi",
        "masih", "sudah", "udah", "telah", "belum", "blm", "sedang", "baru", "barusan", "tadi", "nanti",
        "besok", "lusa", "kemarin", "sekarang", "skrg", "selalu", "sering", "kadang", "pernah",
        "tidak", "bukan", "nggak", "gak", "ga", "tanpa", "hanya", "cuma", "saja", "aja", "juga",
        "pula", "pun", "paling", "sangat", "amat", "sekali", "banget", "lebih", "kurang", "agak",
        "cukup", "terlalu", "bahkan", "tentu", "mungkin", "kira-kira", "nyaris", "hampir", "langsung",
        "segera", "tiba-tiba", "mendadak", "rupanya", "ternyata", "memang", "sebenarnya", "pastinya",
        "pokoknya", "makanya", "asal", "supaya", "biar", "padahal", "bagaimanapun", "apapun", "siapapun",

        // Question Words
        "apa", "apakah", "siapa", "siapakah", "dimana", "kemana", "darimana", "kenapa", "mengapa",
        "bagaimana", "gimana", "berapa", "berapakah", "kapan", "kapankah", "mana", "manakah",

        // Time, Days, Numbers
        "hari", "tanggal", "bulan", "tahun", "jam", "menit", "detik", "pagi", "siang", "sore", "malam",
        "subuh", "senja", "fajar", "tengah", "senin", "selasa", "rabu", "kamis", "jumat", "sabtu", "minggu",
        "weekend", "mingguan", "bulanan", "tahunan", "harian", "satu", "dua", "tiga", "empat", "lima",
        "enam", "tujuh", "delapan", "sembilan", "sepuluh", "sebelas", "dua belas", "ratus", "ribu", "juta",
        "miliar", "triliun", "pertama", "kedua", "ketiga", "keempat", "kelima", "terakhir", "awal", "akhir",
        "jadwal", "periode", "durasi", "tempo",

        // Everyday Nouns, Places, Office & Technology
        "rumah", "kantor", "sekolah", "kampus", "toko", "warung", "pasar", "mall", "hotel", "restoran",
        "kafe", "stasiun", "terminal", "bandara", "pelabuhan", "jalan", "gang", "gedung", "kamar",
        "ruang", "dapur", "toilet", "tempat", "lokasi", "daerah", "kota", "desa", "negeri", "negara",
        "dunia", "alam", "bumi", "langit", "udara", "air", "api", "tanah", "laut", "sungai", "danau",
        "gunung", "pantai", "taman", "uang", "harga", "biaya", "saldo", "rekening", "dompet", "kartu",
        "bank", "atm", "hp", "handphone", "ponsel", "laptop", "komputer", "keyboard", "layar",
        "baterai", "charger", "kabel", "kuota", "wifi", "sinyal", "jaringan", "internet", "web",
        "website", "link", "aplikasi", "app", "apk", "akun", "password", "login", "email", "chat",
        "pesan", "grup", "kontak", "nomor", "panggilan", "suara", "foto", "gambar", "video", "audio",
        "musik", "lagu", "kamera", "file", "dokumen", "folder", "kode", "info", "informasi", "berita",
        "status", "story", "post", "komentar", "like", "notifikasi", "pengaturan", "fitur", "versi",
        "update", "download", "install", "masalah", "kendala", "solusi", "cara", "tips", "ide",
        "saran", "pilihan", "keputusan", "rencana", "tujuan", "hasil", "proses", "ujian", "tugas",
        "kerjaan", "pekerjaan", "proyek", "rapat", "meeting", "acara", "liburan", "makanan", "minuman",
        "nasi", "mie", "roti", "daging", "ayam", "ikan", "telur", "sayur", "buah", "kopi", "teh",
        "susu", "jus", "es", "gula", "garam", "baju", "celana", "sepatu", "sandal", "tas", "topi",
        "kacamata", "motor", "mobil", "sepeda", "bus", "kereta", "pesawat", "kapal", "helm", "jaket",
        "kunci", "pintu", "jendela", "meja", "kursi", "lampu", "kipas", "ac", "televisi", "kulkas",
        "kursor", "cursor", "geser", "panah", "tombol", "layar", "ketukan", "sentuhan", "getaran",
        "getar", "haptic", "suara", "klik", "spasi", "enter", "kembali", "hapus", "huruf", "angka",

        // Conversational, Indonesian Slang & Chat Terms
        "iya", "ya", "oke", "siap", "sip", "mantul", "asik", "boleh", "silakan", "monggo", "permisi",
        "maaf", "maafkan", "sorry", "sory", "tolong", "please", "makasih", "terima kasih", "thanks",
        "sama-sama", "halo", "hai", "hei", "selamat", "kabar", "salam", "gapapa", "santai aja",
        "beneran", "serius", "waduh", "astaga", "aduh", "wah", "wkwk", "hehe", "haha", "wkwkwk",
        "kosakata", "rekomendasi", "rekomen", "pilihan", "typo", "kurang", "huruf", "salah", "ketik",
        "lebih", "banyak", "ototmatis", "nulis", "ketikan", "perbaiki", "perbaikan", "kamus", "terjemah",
        "terjemahan", "translate", "artikan", "kirimkan", "bagikan", "salin", "tempel", "potong",
        "baper", "mager", "kepo", "curhat", "nongkrong", "ngopi", "otw", "kuy", "gaskeun", "gas",
        "mantap", "mantap jiwa", "keren abis", "kece", "parah", "anjay", "anjir", "gila", "asli",
        "bocil", "pansos", "sultan", "receh", "cuan", "halu", "julid", "bucin", "ambyar",
        "mencet", "pencet", "dipencet", "kepencet", "muncul", "jempol", "kegedean", "kekecilan",
        "ngelag", "ngelek", "lag", "lemot", "enggak", "ngerti", "pake", "dipake", "nyambung",
        "soalnya", "malah", "kayak", "kayaknya", "emang", "doang", "nyari", "bales", "benerin",
        "benarin", "koreksi", "kadang-kadang", "gitu", "gini", "begini", "begitu", "kemaren",
        "teruskan", "lanjutkan", "maoneart", "android", "whatsapp", "google", "samsung", "iphone",

        // Extensive KBBI Affixed & Long Words (ke-...-an, pe-...-an, me-...-kan, ber-..., ter-...)
        "kehilangan", "keberhasilan", "kesejahteraan", "kesempatan", "keputusan", "kemenangan", "kekalahan",
        "kekecewaan", "keberadaan", "kemampuan", "kebutuhan", "kegiatan", "keadaan", "kehadiran", "keselamatan",
        "kesehatan", "kesulitan", "kemudahan", "keinginan", "kenyataan", "kepercayaan", "keindahan", "kejadian",
        "kebersihan", "keamanan", "kesalahan", "kebenaran", "keberanian", "kekuatan", "kelemahan", "kebanggaan",
        "kebahagiaan", "kesedihan", "kegembiraan", "kegagalan", "kerinduan", "kemarahan", "kebencian", "kedamaian",
        "kebijakan", "kecepatan", "kejelasan", "keterangan", "keperluan", "kewajiban", "kemungkinan", "kesepakatan",
        "kepentingan", "kerjasama", "kekurangan", "kelebihan", "kesadaran", "keadilan", "kenyamanan", "keistimewaan",
        "keterlambatan", "kebersamaan", "kepadatan", "kehangatan", "kesejukan", "ketenangan", "kesempurnaan",
        "kelayakan", "keterbukaan", "ketertiban", "kegelisahan", "kepandaian", "kemiskinan", "kekayaan", "kemakmuran",
        "pembelajaran", "pemeriksaan", "penyelesaian", "pengembangan", "pembangunan", "peningkatan", "pengurangan",
        "pembayaran", "pengiriman", "penerimaan", "pendaftaran", "pengaturan", "pengelolaan", "pendidikan",
        "pekerjaan", "pelayanan", "pengawasan", "pertemuan", "perjalanan", "perjanjian", "perbedaan", "perubahan",
        "perkembangan", "permainan", "perhatian", "pertanyaan", "peringatan", "perkiraan", "pertimbangan",
        "persiapan", "peralatan", "perusahaan", "perjuangan", "pembicaraan", "penglihatan", "pendengaran",
        "pencarian", "pembelian", "penjualan", "penyimpanan", "penggunaan", "pemakaian", "pertahanan",
        "menjelaskan", "menunjukkan", "mengatakan", "menyatakan", "meningkatkan", "mengembangkan", "menggunakan",
        "membutuhkan", "mendapatkan", "menemukan", "memberikan", "menyelesaikan", "mempersiapkan", "mengirimkan",
        "menyampaikan", "menginformasikan", "menanyakan", "memastikan", "menghubungi", "mengunjungi", "melakukan",
        "menciptakan", "menginginkan", "menghilangkan", "memperbaiki", "menjalankan", "menghentikan", "menggantikan",
        "membatalkan", "mengaktifkan", "menghidupkan", "mematikan", "menyediakan", "menghasilkan", "menyelamatkan",
        "mencantumkan", "mengecek", "mengkonfirmasi", "mengikhlaskan", "mempertahankan", "memperjuangkan",
        "berjalan", "berbicara", "berharap", "berjuang", "berkembang", "berkunjung", "berpikir", "berusaha",
        "bertemu", "berkumpul", "beristirahat", "berpindah", "bersemangat", "bertanggungjawab", "berlangsung",
        "berpartisipasi", "berkomunikasi", "beradaptasi", "berkualitas", "berpengalaman", "bermanfaat", "berbahaya",
        "beruntung", "berhasil", "berubah", "bergabung", "bersama",
        "terjadi", "termasuk", "terlihat", "terdengar", "terkenal", "terbuka", "tertutup", "terbaca", "tertulis",
        "tergantung", "terkait", "terhubung", "terpilih", "terbaik", "tercepat", "terpenting", "terbesar",
        "terkecil", "terbaru", "terlama", "termurah", "termahal", "terbatas", "tertinggi", "terendah", "tersedia",
        "tercatat", "terlambat", "terselesaikan", "tercapai"
    )

    // Comprehensive English Dictionary
    private val englishWords = linkedSetOf(
        "the", "be", "to", "of", "and", "a", "in", "that", "have", "i", "it", "for", "not", "on",
        "with", "he", "as", "you", "do", "at", "this", "but", "his", "by", "from", "they", "we",
        "say", "her", "she", "or", "an", "will", "my", "one", "all", "would", "there", "their",
        "what", "so", "up", "out", "if", "about", "who", "get", "which", "go", "me", "when", "make",
        "can", "like", "time", "no", "just", "him", "know", "take", "people", "into", "year", "your",
        "good", "some", "could", "them", "see", "other", "than", "then", "now", "look", "only", "come",
        "its", "over", "think", "also", "back", "after", "use", "two", "how", "our", "work", "first",
        "well", "way", "even", "new", "want", "because", "any", "these", "give", "day", "most", "us",
        "hello", "thanks", "please", "sorry", "welcome", "tomorrow", "yesterday", "meeting", "great",
        "love", "happy", "need", "help", "send", "call", "home", "phone", "today", "money", "message",
        "chat", "typing", "keyboard", "setting", "download", "app", "file", "open", "close", "start",
        "finish", "ready", "yes", "sure", "fine", "cool", "nice", "right", "wrong", "more", "less"
    )

    private val customWords = mutableSetOf<String>()
    @Volatile private var cachedIndonesianDict: Set<String> = indonesianWords
    @Volatile private var cachedEnglishDict: Set<String> = englishWords

    // ThreadLocal reusable 3-row buffer for zero-allocation Damerau-Levenshtein (eliminates GC pauses on 120Hz typing)
    private val dlRowBuffers = ThreadLocal.withInitial {
        Array(3) { IntArray(64) }
    }

    private fun refreshCombinedDicts() {
        cachedIndonesianDict = if (customWords.isEmpty()) indonesianWords else LinkedHashSet<String>(indonesianWords.size + customWords.size).apply {
            addAll(indonesianWords)
            addAll(customWords)
        }
        cachedEnglishDict = if (customWords.isEmpty()) englishWords else LinkedHashSet<String>(englishWords.size + customWords.size).apply {
            addAll(englishWords)
            addAll(customWords)
        }
    }

    // 74,500+ Official KBBI Dictionary loaded in background for instant O(log N) prefix retrieval
    private val kbbiWords = ArrayList<String>(75000)
    private val kbbiSet = HashSet<String>(75000)
    @Volatile private var kbbiSnapshot: List<String> = emptyList()
    @Volatile private var kbbiByCharLen: Map<Char, Map<Int, List<String>>> = emptyMap()

    // User Dynamic Self-Learning Dictionary (tracks words user frequently types, prioritizes top frequencies)
    private val userDictionary = ConcurrentHashMap<String, Int>()
    private val unverifiedWordCounts = ConcurrentHashMap<String, Int>()
    private var isUserDictDirty = false
    private var saveUserDictJob: Job? = null

    private val engineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        loadCustomDictionary()
        loadUserDictionary()
        loadKbbiDictionary()
    }

    private fun loadCustomDictionary() {
        try {
            val dictDir = File(context.filesDir, "dictionaries")
            if (dictDir.exists()) {
                dictDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.extension == "dict") {
                        file.readLines().forEach { line ->
                            val word = line.trim().lowercase()
                            if (word.isNotEmpty()) customWords.add(word)
                        }
                    }
                }
            }
            refreshCombinedDicts()
        } catch (_: Exception) {}
    }

    private fun loadUserDictionary() {
        try {
            val file = File(context.filesDir, "user_dictionary.txt")
            if (file.exists()) {
                file.forEachLine { line ->
                    val parts = line.split("|")
                    if (parts.size >= 2) {
                        val word = parts[0].trim().lowercase()
                        val freq = parts[1].trim().toIntOrNull() ?: 1
                        if (word.isNotEmpty()) {
                            userDictionary[word] = freq
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    private fun loadKbbiDictionary() {
        engineScope.launch {
            try {
                context.assets.open("dictionaries/id.dict").use { input ->
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                        var line: String?
                        val tempWords = ArrayList<String>(75000)
                        while (reader.readLine().also { line = it } != null) {
                            val w = line?.trim()?.lowercase() ?: continue
                            if (w.isNotEmpty()) {
                                tempWords.add(w)
                            }
                        }
                        tempWords.sort()
                        val byCharLen = HashMap<Char, HashMap<Int, ArrayList<String>>>()
                        for (w in tempWords) {
                            if (w.length >= 2) {
                                val lenMap = byCharLen.getOrPut(w[0]) { HashMap() }
                                lenMap.getOrPut(w.length) { ArrayList() }.add(w)
                            }
                        }
                        synchronized(kbbiWords) {
                            kbbiWords.clear()
                            kbbiWords.addAll(tempWords)
                            kbbiSet.clear()
                            kbbiSet.addAll(tempWords)
                            kbbiSnapshot = ArrayList(tempWords)
                            kbbiByCharLen = byCharLen
                        }
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    private fun isCoreDictionaryWord(w: String): Boolean {
        if (customWords.contains(w)) return true
        if (indonesianWords.contains(w)) return true
        if (englishWords.contains(w)) return true
        if (nextWordMapId.containsKey(w) || nextWordMapEn.containsKey(w)) return true
        synchronized(kbbiWords) {
            if (kbbiSet.contains(w)) return true
        }
        return false
    }

    /**
     * Record words typed or selected by the user to boost their prediction ranking.
     * Unrecognized words typed freely must appear at least twice before entering userDictionary,
     * preventing one-off typos from poisoning future suggestions and auto-correction.
     */
    fun recordWordUsage(rawWord: String, weight: Int = 1, forceLearn: Boolean = false) {
        val cleaned = rawWord.trim().lowercase().filter { it.isLetter() || it == '-' }
        if (cleaned.length < 2) return

        val existingFreq = userDictionary[cleaned] ?: 0
        if (!forceLearn && existingFreq < 2 && !isCoreDictionaryWord(cleaned)) {
            val seenCount = (unverifiedWordCounts[cleaned] ?: 0) + 1
            if (seenCount < 2) {
                unverifiedWordCounts[cleaned] = seenCount
                return
            }
            unverifiedWordCounts.remove(cleaned)
            userDictionary[cleaned] = 2
        } else {
            userDictionary[cleaned] = existingFreq + weight
        }
        isUserDictDirty = true

        saveUserDictJob?.cancel()
        saveUserDictJob = engineScope.launch {
            delay(1500)
            persistUserDictionary()
        }
    }

    private fun persistUserDictionary() {
        if (!isUserDictDirty) return
        try {
            val file = File(context.filesDir, "user_dictionary.txt")
            val tempFile = File(context.filesDir, "user_dictionary.tmp")
            tempFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                for ((w, freq) in userDictionary) {
                    writer.write("$w|$freq\n")
                }
            }
            if (tempFile.exists()) {
                tempFile.renameTo(file)
            }
            isUserDictDirty = false
        } catch (_: Throwable) {}
    }

    fun flushUserDictionary() {
        if (isUserDictDirty) {
            persistUserDictionary()
        }
    }

    fun destroy() {
        try {
            flushUserDictionary()
            engineScope.cancel()
        } catch (_: Throwable) {}
    }

    fun findKbbiPrefixMatches(prefix: String, maxCount: Int = 8): List<String> {
        val list = kbbiSnapshot
        if (list.isEmpty()) return emptyList()

        var idx = Collections.binarySearch(list, prefix)
        if (idx < 0) {
            idx = -(idx + 1)
        }
        val matches = ArrayList<String>()
        var count = 0
        val fetchLimit = (maxCount * 3).coerceAtLeast(maxCount)
        while (idx < list.size && count < fetchLimit) {
            val candidate = list[idx]
            if (candidate.startsWith(prefix)) {
                matches.add(candidate)
                count++
                idx++
            } else {
                break
            }
        }
        return matches.sortedBy { it.length }.take(maxCount)
    }

    /**
     * Ken Kocienda's Apple iOS Predictive Hit-Target Engine:
     * Predicts probable next characters based on the currently typed word prefix.
     * Used by KeyboardLayout to dynamically expand the touch hit-zone of likely keys
     * and shrink unlikely keys, dramatically cutting typing typos.
     */
    fun predictNextCharacters(prefix: String, lang: String): Set<Char> {
        val p = prefix.trim().lowercase()
        if (p.isEmpty()) return emptySet()

        val nextChars = HashSet<Char>(26)

        // 1. High priority: User's dynamic learned dictionary
        for ((w, freq) in userDictionary) {
            if (freq >= 2 && w.length > p.length && w.startsWith(p)) {
                nextChars.add(w[p.length])
            }
        }

        // 2. Comprehensive 74,500+ KBBI Vocabulary (O(26 log N) unbiased next-char lookup)
        val list = kbbiSnapshot
        if (list.isNotEmpty() && lang != "en") {
            for (ch in 'a'..'z') {
                val probe = p + ch
                var idx = Collections.binarySearch(list, probe)
                if (idx < 0) idx = -(idx + 1)
                if (idx < list.size && list[idx].startsWith(probe)) {
                    nextChars.add(ch)
                }
            }
        }

        // 3. Built-in high-frequency / English dictionary
        val baseDict = if (lang == "en") englishWords else indonesianWords
        for (w in baseDict) {
            if (w.length > p.length && w.startsWith(p)) {
                nextChars.add(w[p.length])
            }
        }

        return nextChars
    }

    /**
     * Checks if a word belongs to the high-frequency common Indonesian words or user's dictionary
     */
    fun isCommonWord(word: String): Boolean {
        val w = word.lowercase()
        return indonesianWords.contains(w) || (userDictionary[w] ?: 0) >= 2 || nextWordMapId.containsKey(w)
    }

    /**
     * Checks if a word is a valid, recognized word in any of our dictionaries:
     * - User's verified personal vocabulary (freq >= 2)
     * - 74,500+ Official KBBI vocabulary
     * - Indonesian or English common vocabulary
     * - Next-word conversational models
     */
    fun isKnownWord(word: String, lang: String = "id"): Boolean {
        val w = word.trim().lowercase()
        if (w.isEmpty()) return false
        if ((userDictionary[w] ?: 0) >= 2) return true
        return isCoreDictionaryWord(w)
    }

    /**
     * Gathers all candidate words matching the gesture swipe start and end characters.
     * Uses indexed search across user dictionary, common words, next-word predictions, and 75k KBBI.
     */
    fun findSwipeCandidates(startChar: Char, endChar: Char, lang: String): List<String> {
        val candidates = LinkedHashSet<String>()
        val startStr = startChar.toString()
        val neighbors = qwertyNeighbors[endChar] ?: ""

        // 1. User typed words (highest priority personal dictionary)
        for ((word, _) in userDictionary) {
            if (word.length >= 2 && word.first() == startChar) {
                if (word.last() == endChar || neighbors.contains(word.last())) {
                    candidates.add(word)
                }
            }
        }

        // 2. High Frequency everyday words
        for (word in indonesianWords) {
            if (word.length >= 2 && word.first() == startChar) {
                if (word.last() == endChar || neighbors.contains(word.last())) {
                    candidates.add(word)
                }
            }
        }

        // 3. Next-Word Prediction keywords
        for (word in nextWordMapId.keys) {
            if (word.length >= 2 && word.first() == startChar) {
                if (word.last() == endChar || neighbors.contains(word.last())) {
                    candidates.add(word)
                }
            }
        }

        // 4. English words if active language is English
        if (lang == "en") {
            for (word in nextWordMapEn.keys) {
                if (word.length >= 2 && word.first() == startChar) {
                    if (word.last() == endChar || neighbors.contains(word.last())) {
                        candidates.add(word)
                    }
                }
            }
        }

        // 5. 75,000 KBBI Dictionary (Indexed binary search by startChar)
        val list = kbbiSnapshot
        if (list.isNotEmpty()) {
            var idx = Collections.binarySearch(list, startStr)
            if (idx < 0) {
                idx = -(idx + 1)
            }
            while (idx < list.size) {
                val w = list[idx]
                if (!w.startsWith(startStr)) break
                if (w.length >= 2 && (w.last() == endChar || neighbors.contains(w.last()))) {
                    candidates.add(w)
                }
                idx++
            }
        }

        return candidates.toList()
    }

    /**
     * Next-Word Prediction for continuous predictive typing ("Nulis Otomatis")
     * Triggered when cursor follows a space or punctuation.
     */
    fun getNextWordPredictions(previousWord: String, lang: String): List<String> {
        val word = previousWord.trim().lowercase()
        if (word.isEmpty()) {
            return if (lang == "en") defaultEnglishSuggestions else defaultIndonesianSuggestions
        }

        val map = if (lang == "en") nextWordMapEn else nextWordMapId
        val predictions = map[word]
        if (!predictions.isNullOrEmpty()) {
            return predictions.take(8)
        }

        // Fallback default suggestions
        return if (lang == "en") defaultEnglishSuggestions else defaultIndonesianSuggestions
    }

    /**
     * Main word correction & suggestions:
     * - Empty input -> default high-frequency prompts
     * - Abbreviations & Slang -> instant expansion ("kmu" -> "kamu", "bsa" -> "bisa", "juha" -> "juga")
     * - Prefix completions -> words starting with input prefix (as letters are typed or backspaced)
     * - Typo Buster -> Damerau-Levenshtein distance (missing letter, extra letter, swapped letters, QWERTY proximity)
     */
    fun getSuggestions(input: String, lang: String): List<String> {
        val word = input.trim().lowercase()

        if (word.isEmpty()) {
            val frequentUserWords = userDictionary.entries
                .filter { it.value >= 2 || isCoreDictionaryWord(it.key) }
                .sortedByDescending { it.value }
                .take(6)
                .map { it.key }
            if (frequentUserWords.isNotEmpty()) {
                return frequentUserWords
            }
            return if (lang == "en") defaultEnglishSuggestions else defaultIndonesianSuggestions
        }

        val dict = when (lang) {
            "en" -> cachedEnglishDict
            else -> cachedIndonesianDict
        }

        val result = linkedSetOf<String>()
        val isCoreKnown = isKnownWord(word, lang)
        val isCommon = isCommonWord(word)

        // 1. Direct Abbreviation / Chat Slang match
        commonAbbreviations[word]?.let { expansions ->
            for (exp in expansions) {
                result.add(exp)
                if (result.size >= 8) return result.toList()
            }
        }

        // 2. SELF-LEARNING USER DICTIONARY (verified words only: freq >= 2 or valid dictionary word)
        val learnedMatches = userDictionary.entries
            .filter { (it.value >= 2 || isCoreDictionaryWord(it.key)) && it.key.startsWith(word) }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.key == word }.thenByDescending { it.value })
            .take(6)
            .map { it.key }
        for (lm in learnedMatches) {
            result.add(lm)
            if (result.size >= 8) return result.toList()
        }

        // 3. Exact match in dictionary
        if (isCoreKnown) {
            result.add(word)
        }

        // 4A. For unrecognized words OR uncommon KBBI words (e.g. "ladang" vs "kadang"):
        // Run Typo Buster before obscure KBBI prefixes flood the suggestion bar.
        if ((!isCoreKnown && word.length >= 2) || (isCoreKnown && !isCommon && word.length >= 4)) {
            val onlyDist1Common = isCoreKnown
            val typoMatches = collectTypoCandidates(word, lang, dict, onlyDist1Common = onlyDist1Common)
            for (tm in typoMatches) {
                result.add(tm)
                if (result.size >= 8) return result.toList()
            }
        }

        // 5. Prefix Matches from High-Frequency Built-in words
        val prefixMatches = dict.filter { it.startsWith(word) }
            .sortedWith(compareBy({ it.length }, { it }))
        for (pm in prefixMatches) {
            result.add(pm)
            if (result.size >= 8) return result.toList()
        }

        // 6. Prefix Matches from Comprehensive 74,500+ KBBI Dictionary (Instant Binary Search)
        if (lang != "en") {
            val kbbiMatches = findKbbiPrefixMatches(word, maxCount = 8)
            for (km in kbbiMatches) {
                result.add(km)
                if (result.size >= 8) return result.toList()
            }
        }

        // 7. Subsequence matches ONLY for short missing-vowel abbreviations (length 2..4)
        if (!isCoreKnown && word.length in 2..4) {
            val subseqMatches = dict.filter { candidate ->
                candidate.length <= word.length + 3 && isSubsequence(word, candidate)
            }.sortedBy { it.length }
            for (sm in subseqMatches) {
                result.add(sm)
                if (result.size >= 8) return result.toList()
            }
        }

        // Fallback: If still empty, preserve user input
        if (result.isEmpty()) {
            result.add(input)
        }

        return result.take(8).toList()
    }

    private fun collectTypoCandidates(
        word: String,
        lang: String,
        dict: Set<String>,
        onlyDist1Common: Boolean
    ): List<String> {
        val maxDist = if (onlyDist1Common || word.length <= 5) 1 else 2
        val typoCandidates = mutableListOf<Pair<String, Int>>()
        val seen = HashSet<String>(64)

        fun evaluateCandidate(candidate: String) {
            if (candidate == word || candidate.length < 2) return
            if (!seen.add(candidate)) return
            if (abs(candidate.length - word.length) > maxDist) return
            if (onlyDist1Common && !isCommonWord(candidate)) return

            val firstMatchesOrNeighbor = candidate[0] == word[0] || isQwertyNeighbor(word[0], candidate[0])
            val isFirstTwoTransposed = word.length >= 2 && candidate.length >= 2 &&
                word[0] == candidate[1] && word[1] == candidate[0]
            if (word.length >= 3 && !firstMatchesOrNeighbor && !isFirstTwoTransposed) {
                return
            }

            val dist = damerauLevenshteinBounded(word, candidate, maxDist)
            if (dist <= maxDist) {
                var score = dist * 25
                if (candidate[0] == word[0]) {
                    score -= 8
                } else if (isQwertyNeighbor(word[0], candidate[0])) {
                    score -= 2
                }
                if (candidate.length == word.length) {
                    var neighborMatches = 0
                    for (i in word.indices) {
                        if (word[i] != candidate[i] && isQwertyNeighbor(word[i], candidate[i])) {
                            neighborMatches++
                        }
                    }
                    score -= neighborMatches * 6
                }
                if (isCommonWord(candidate)) {
                    score -= 12
                }
                val userFreq = userDictionary[candidate] ?: 0
                if (userFreq >= 2) {
                    score -= min(14, userFreq * 2)
                }
                score += abs(candidate.length - word.length) * 2
                typoCandidates.add(Pair(candidate, score))
            }
        }

        // 1. Scan all built-in high-frequency words (never break early!)
        for (c in dict) {
            evaluateCandidate(c)
        }

        // 2. Scan verified user personal dictionary
        for ((c, freq) in userDictionary) {
            if (freq >= 2) {
                evaluateCandidate(c)
            }
        }

        // 3. Scan indexed 74,500+ KBBI buckets matching start char / QWERTY neighbors and length
        if (lang != "en" && !onlyDist1Common) {
            val index = kbbiByCharLen
            if (index.isNotEmpty()) {
                val startChars = LinkedHashSet<Char>(8)
                startChars.add(word[0])
                qwertyNeighbors[word[0]]?.forEach { startChars.add(it) }
                if (word.length >= 2) {
                    startChars.add(word[1])
                }
                val minLen = (word.length - maxDist).coerceAtLeast(2)
                val maxLen = word.length + maxDist
                for (sc in startChars) {
                    val lenMap = index[sc] ?: continue
                    for (len in minLen..maxLen) {
                        val bucket = lenMap[len] ?: continue
                        for (c in bucket) {
                            evaluateCandidate(c)
                        }
                    }
                }
            }
        }

        typoCandidates.sortWith(compareBy<Pair<String, Int>> { it.second }.thenBy { it.first.length })
        return typoCandidates.take(6).map { it.first }
    }

    private fun isSubsequence(sub: String, target: String): Boolean {
        if (sub.isEmpty()) return true
        if (target.length < sub.length) return false
        var i = 0
        var j = 0
        while (i < sub.length && j < target.length) {
            if (sub[i] == target[j]) {
                i++
            }
            j++
        }
        return i == sub.length
    }

    private fun isQwertyNeighbor(c1: Char, c2: Char): Boolean {
        return qwertyNeighbors[c1]?.contains(c2) == true || qwertyNeighbors[c2]?.contains(c1) == true
    }

    /**
     * Zero-allocation, early-exit banded Damerau-Levenshtein distance.
     * Returns maxDist + 1 immediately as soon as no valid alignment within maxDist is possible.
     */
    private fun damerauLevenshteinBounded(s1: String, s2: String, maxDist: Int): Int {
        val len1 = s1.length
        val len2 = s2.length
        if (abs(len1 - len2) > maxDist) return maxDist + 1
        if (len1 == 0) return len2
        if (len2 == 0) return len1

        val bufs = dlRowBuffers.get()!!
        val needed = len2 + 1
        if (bufs[0].size < needed) {
            val newSize = maxOf(needed, 64)
            bufs[0] = IntArray(newSize)
            bufs[1] = IntArray(newSize)
            bufs[2] = IntArray(newSize)
        }
        var prevPrev = bufs[0]
        var prev = bufs[1]
        var curr = bufs[2]

        for (j in 0..len2) prev[j] = j

        for (i in 1..len1) {
            curr[0] = i
            var rowMin = i
            val c1 = s1[i - 1]
            for (j in 1..len2) {
                val c2 = s2[j - 1]
                val cost = if (c1 == c2) 0 else 1
                var v = min(
                    min(prev[j] + 1, curr[j - 1] + 1),
                    prev[j - 1] + cost
                )
                if (i > 1 && j > 1 && c1 == s2[j - 2] && s1[i - 2] == c2) {
                    val trans = prevPrev[j - 2] + 1
                    if (trans < v) v = trans
                }
                curr[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > maxDist) {
                return maxDist + 1
            }
            val tmp = prevPrev
            prevPrev = prev
            prev = curr
            curr = tmp
        }
        return prev[len2]
    }

    /**
     * Determines whether a candidate is a confident auto-correction match for a typed word.
     * HARD RULE: Valid, recognized words in KBBI / user dictionary are NEVER replaced automatically on spacebar!
     */
    fun isCorrectionMatch(typedWord: String, candidate: String, lang: String = "id"): Boolean {
        val typed = typedWord.trim().lowercase()
        val cand = candidate.trim().lowercase()
        if (typed.isEmpty() || cand.isEmpty()) return false
        if (typed == cand) return false
        if (typed.length < 2 || cand.length < 2) return false

        // 1. HARD RULE: If the user typed a recognized/valid word in KBBI or dictionary, NEVER auto-replace!
        if (isKnownWord(typed, lang)) {
            return false
        }

        // 2. Direct abbreviation / chat slang match (e.g. "kmu" -> "kamu", "bsa" -> "bisa", "jg" -> "juga")
        val expansions = commonAbbreviations[typed]
        if (expansions != null && expansions.contains(cand)) {
            return true
        }

        // 3. Typo correction via Damerau-Levenshtein distance:
        // Must start with identical or adjacent QWERTY character to prevent aggressive unrelated replacements
        if (typed.isNotEmpty() && cand.isNotEmpty()) {
            val firstTyped = typed[0]
            val firstCand = cand[0]
            if (firstTyped != firstCand && !isQwertyNeighbor(firstTyped, firstCand)) {
                return false
            }
        }

        val maxDist = if (typed.length <= 5) 1 else 2
        val dist = damerauLevenshteinBounded(typed, cand, maxDist)
        if (dist > maxDist) return false
        if (dist == 2 && !isCommonWord(cand)) {
            return false
        }
        return true
    }

    /**
     * Synchronous, race-free auto-correction resolver called on Spacebar press.
     * Bypasses UI debounce lag so rapid two-thumb typists never get corrected against stale prefixes.
     */
    fun getBestAutoCorrection(typedWord: String, lang: String = "id"): String? {
        val typed = typedWord.trim().lowercase()
        if (typed.length < 3) return null
        if (isKnownWord(typed, lang)) return null

        val abbrev = commonAbbreviations[typed]?.firstOrNull()
        if (abbrev != null && !abbrev.equals(typed, ignoreCase = true)) {
            return abbrev
        }

        val dict = when (lang) {
            "en" -> cachedEnglishDict
            else -> cachedIndonesianDict
        }
        val bestTypo = collectTypoCandidates(typed, lang, dict, onlyDist1Common = false).firstOrNull()
            ?: return null
        return if (isCorrectionMatch(typed, bestTypo, lang)) bestTypo else null
    }
}
