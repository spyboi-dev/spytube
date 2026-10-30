package com.spytube.app

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class NxShaExtractorTest {

    private val KEY = "f4488ab4da401203d23baa129fc546153898162524635d6776826d0c867ccaa3"

    private fun evpBytesToKey(password: ByteArray, salt: ByteArray, keyLen: Int, ivLen: Int): Pair<ByteArray, ByteArray> {
        val md = MessageDigest.getInstance("MD5")
        val total = keyLen + ivLen
        val result = ByteArray(total)
        var offset = 0
        var prevDigest = ByteArray(0)

        while (offset < total) {
            md.reset()
            if (prevDigest.isNotEmpty()) {
                md.update(prevDigest)
            }
            md.update(password)
            md.update(salt)
            prevDigest = md.digest()

            val toCopy = minOf(prevDigest.size, total - offset)
            System.arraycopy(prevDigest, 0, result, offset, toCopy)
            offset += toCopy
        }

        return Pair(result.copyOfRange(0, keyLen), result.copyOfRange(keyLen, total))
    }

    private fun encrypt(plainText: String, keyStr: String): String {
        val salt = ByteArray(8)
        SecureRandom().nextBytes(salt)
        val (key, iv) = evpBytesToKey(keyStr.toByteArray(Charsets.UTF_8), salt, 32, 16)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        val prefix = "Salted__".toByteArray(Charsets.UTF_8)
        val full = ByteArray(prefix.size + salt.size + encrypted.size)
        System.arraycopy(prefix, 0, full, 0, prefix.size)
        System.arraycopy(salt, 0, full, prefix.size, salt.size)
        System.arraycopy(encrypted, 0, full, prefix.size + salt.size, encrypted.size)

        return Base64.getUrlEncoder().withoutPadding().encodeToString(full)
    }

    private fun decrypt(base64Url: String, keyStr: String): String {
        var b64 = base64Url.replace('-', '+').replace('_', '/')
        while (b64.length % 4 != 0) b64 += "="
        val full = Base64.getDecoder().decode(b64)

        val prefix = String(full.copyOfRange(0, 8), Charsets.UTF_8)
        assertEquals("Salted__", prefix)

        val salt = full.copyOfRange(8, 16)
        val ciphertext = full.copyOfRange(16, full.size)

        val (key, iv) = evpBytesToKey(keyStr.toByteArray(Charsets.UTF_8), salt, 32, 16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val decrypted = cipher.doFinal(ciphertext)

        return String(decrypted, Charsets.UTF_8)
    }

    @Test
    fun testEncryptDecryptRoundtrip() {
        val original = """{"tmdbId":"533535","type":"movie","_req_ts":123456789}"""
        val encrypted = encrypt(original, KEY)
        val decrypted = decrypt(encrypted, KEY)
        assertEquals(original, decrypted)
    }

    @Test
    fun testFetchNxShaNitroStream() {
        val payload = JsonObject().apply {
            addProperty("provider", "nitro")
            addProperty("tmdbId", "533535")
            addProperty("type", "movie")
            addProperty("ex_lang", true)
            addProperty("_req_ts", System.currentTimeMillis())
            addProperty("_req_salt", "unit_test_salt")
        }

        val encryptedQ = URLEncoder.encode(encrypt(payload.toString(), KEY), "UTF-8")
        val endpoint = "https://nxsha.space/api/sources?q=$encryptedQ"

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://nxsha.space/embed/movie/533535?lang=hi&disable_dl_button=true&disable_app_ad=true")
            connectTimeout = 12000
            readTimeout = 12000
        }

        val responseCode = conn.responseCode
        assertEquals(200, responseCode)

        val responseText = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JsonParser.parseString(responseText).asJsonObject
        assertTrue(json.has("_hash"))

        val hash = json.get("_hash").asString
        val decryptedJsonStr = decrypt(hash, KEY)
        println("Decrypted payload: $decryptedJsonStr")
        val decryptedJson = JsonParser.parseString(decryptedJsonStr).asJsonObject
        assertTrue(decryptedJson.has("sources"))

        val sources = decryptedJson.getAsJsonArray("sources")
        assertTrue("Sources must not be empty", sources.size() > 0)
    }

    @Test
    fun testFetchSubtitles() {
        // 1. Get IMDB id from TMDB
        val tmdbUrl = "https://api.themoviedb.org/3/movie/533535/external_ids?api_key=5a4235e50596bd715288dd2ccecc5082"
        val tmdbConn = (URL(tmdbUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 5000
        }
        val tmdbJson = JsonParser.parseString(tmdbConn.inputStream.bufferedReader().use { it.readText() }).asJsonObject
        val imdbId = tmdbJson.get("imdb_id")?.asString
        println("IMDb ID: $imdbId")
        assertNotNull(imdbId)

        // 2. Fetch subtitles from Stremio OpenSubtitles
        val subUrl = "https://opensubtitles-v3.strem.io/subtitles/movie/$imdbId.json"
        val subConn = (URL(subUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0")
            connectTimeout = 5000
            readTimeout = 5000
        }
        val subJson = JsonParser.parseString(subConn.inputStream.bufferedReader().use { it.readText() }).asJsonObject
        val subsArray = subJson.getAsJsonArray("subtitles")
        println("Fetched ${subsArray.size()} subtitles for $imdbId")
        assertTrue("Subtitles must not be empty", subsArray.size() > 0)

        for (i in 0 until minOf(5, subsArray.size())) {
            val s = subsArray.get(i).asJsonObject
            println("Sub $i: lang=${s.get("lang")?.asString}, url=${s.get("url")?.asString}")
        }
    }
}
