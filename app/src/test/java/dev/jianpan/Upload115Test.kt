package dev.jianpan

import dev.jianpan.core.Cipher115
import dev.jianpan.core.Pan115Api
import dev.jianpan.transfer.Transfer
import dev.jianpan.transfer.Upload115
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import net.jpountz.lz4.LZ4Factory
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Upload115Test {
    @get:Rule val temp = TemporaryFolder()

    private fun compressed(text: String): ByteArray {
        val bytes = LZ4Factory.safeInstance().fastCompressor().compress(text.toByteArray())
        val frame = byteArrayOf(bytes.size.toByte(), (bytes.size shr 8).toByte()) + bytes
        return Cipher115.uploadEncrypt(frame)
    }

    @Test fun paddingAfterAnUploadResponseIsNotAnotherCompressedBlock() {
        for (i in 1..16) {
            val json = """{"status":2,"pickcode":"${"0123456789abcdef".take(i)}"}"""
            assertEquals(json, Cipher115.uploadDecrypt(compressed(json)).decodeToString())
        }
        val truncated = byteArrayOf(70, 0, 10, 11)
        assertThrows(IllegalArgumentException::class.java) {
            Cipher115.uploadDecrypt(Cipher115.uploadEncrypt(truncated))
        }
    }

    @Test fun uploadResponseCanHaveTrailingBytesOutsideTheLastCipherBlock() {
        val json = """{"status":7,"statuscode":701,"sign_key":"check","sign_check":"2-7"}"""
        val payload = compressed(json)
        for (length in 0..15) {
            val reply = payload + ByteArray(length) { (it + 43).toByte() }
            assertEquals(json, Cipher115.uploadDecrypt(reply).decodeToString())
        }
        assertThrows(IllegalArgumentException::class.java) {
            Cipher115.uploadDecrypt(payload.copyOf(payload.size - 1))
        }
    }

    private fun api(respond: (Request) -> Response): Pan115Api {
        val http = OkHttpClient.Builder().addInterceptor { respond(it.request()) }.build()
        return Pan115Api(http)
    }

    private fun Request.reply(data: String, encrypted: Boolean = false, etag: String = ""): Response {
        // The 115 initialization endpoint can append a 12-byte suffix to the encrypted body.
        val bytes = if (encrypted) compressed(data) + ByteArray(12) { it.toByte() } else data.toByteArray()
        return Response.Builder().request(this).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(bytes.toResponseBody()).apply { if (etag.isNotEmpty()) header("ETag", etag) }.build()
    }

    private fun Request.missingUpload(code: String = "NoSuchUpload") =
        reply("<Error><Code>$code</Code></Error>").newBuilder().code(404).build()

    private fun multipartFile() = temp.newFile().apply {
        RandomAccessFile(this, "rw").use { it.setLength(10L * 1024 * 1024 + 1) }
    }

    @Test fun retiredCheckpointRestartsWithFreshTargetAndDirectUpload() {
        val file = temp.newFile().apply { writeText("录播说明") }
        val sha = Upload115.digestFile(file, {})
        val old = """{"sha1":"$sha","size":${file.length()},"bucket":"original","object":"old","uploadId":"expired","callback":{},"parts":[{"part":1,"etag":"old-part"}]}"""
        var listed = false
        var sent = false
        var checkpoint = old
        val api = api { req ->
            when (req.url.encodedPath) {
                "/files" -> {
                    val hash = if (sent) sha else "different"
                    req.reply("""{"state":true,"data":[{"fid":"5","n":"up.txt","sha":"$hash","s":${file.length()}}]}""")
                }
                "/files/uploadinfo" -> req.reply("""{"user_id":123,"userkey":"test-key"}""")
                "/3.0/gettoken.php" -> req.reply("""{"AccessKeyId":"key","AccessKeySecret":"secret","SecurityToken":"token"}""")
                "/old" -> {
                    assertEquals("GET", req.method)
                    assertEquals("expired", req.url.queryParameter("uploadId"))
                    assertFalse(listed)
                    listed = true
                    req.missingUpload()
                }
                "/4.0/initupload.php" -> {
                    assertTrue(listed)
                    assertFalse(checkpoint.contains("expired"))
                    assertFalse(checkpoint.contains("old-part"))
                    req.reply("""{"status":1,"bucket":"renewed","object":"new","callback":{"callback":"a","callback_var":"b"}}""", true)
                }
                "/new" -> {
                    assertEquals("renewed.oss-cn-shenzhen.aliyuncs.com", req.url.host)
                    assertEquals("PUT", req.method)
                    assertNull(req.url.query)
                    assertEquals("YQ==", req.header("x-oss-callback"))
                    assertEquals("Yg==", req.header("x-oss-callback-var"))
                    assertArrayEquals(file.readBytes(), Buffer().also { req.body!!.writeTo(it) }.readByteArray())
                    assertFalse(sent)
                    sent = true
                    req.reply("""{"state":true}""")
                }
                else -> error(req.url.encodedPath)
            }
        }
        val task = Transfer(upload = true, node = api.uploadNode("/", "up.txt", file.length()), local = file.path, uploadId = old)
        Upload115(api).upload(task, {}) { saved, done ->
            if (!sent) assertEquals(0L, done)
            checkpoint = saved
        }
        assertTrue(sent)
        assertTrue(JSONObject(checkpoint).getBoolean("awaitingConfirmation"))
    }

    @Test fun missingUploadOnCompletionChecksDirectoryBeforeResending() {
        val file = multipartFile()
        val sha = Upload115.digestFile(file, {})
        var completions = 0
        var listings = 0
        val api = api { req ->
            when (req.url.encodedPath) {
                "/files/uploadinfo" -> req.reply("""{"user_id":123,"userkey":"test-key"}""")
                "/4.0/initupload.php" -> req.reply("""{"status":1,"bucket":"test-upload","object":"test","callback":{"callback":"{}","callback_var":"{}"}}""", true)
                "/3.0/gettoken.php" -> req.reply("""{"AccessKeyId":"key","AccessKeySecret":"secret","SecurityToken":"token"}""")
                "/test" -> when {
                    "uploads" in req.url.queryParameterNames -> req.reply("<Init><UploadId>id</UploadId></Init>")
                    req.method == "PUT" -> req.reply("", etag = "part")
                    else -> {
                        assertEquals(1, ++completions)
                        req.missingUpload()
                    }
                }
                "/files" -> if (++listings == 1) req.reply("""{"state":true,"data":[]}""")
                    else req.reply("""{"state":true,"data":[{"fid":"6","n":"up.txt","sha":"$sha","s":${file.length()}}]}""")
                else -> error(req.url.encodedPath)
            }
        }
        val task = Transfer(upload = true, node = api.uploadNode("/", "up.txt", file.length()), local = file.path)
        assertEquals("6", Upload115(api).upload(task, {}) { _, _ -> }.remoteId)
        assertEquals(1, completions)
    }

    @Test fun onlyMissingUploadsAreResetAndOnlyOneRestartIsAllowed() {
        val file = multipartFile()
        for (code in listOf("NoSuchUpload", "NoSuchBucket")) {
            var sessions = 0
            var checkpoint = ""
            val api = api { req ->
                when (req.url.encodedPath) {
                    "/files" -> req.reply("""{"state":true,"data":[]}""")
                    "/files/uploadinfo" -> req.reply("""{"user_id":123,"userkey":"test-key"}""")
                    "/4.0/initupload.php" -> req.reply("""{"status":1,"bucket":"test-upload","object":"test","callback":{"callback":"{}","callback_var":"{}"}}""", true)
                    "/3.0/gettoken.php" -> req.reply("""{"AccessKeyId":"key","AccessKeySecret":"secret","SecurityToken":"token"}""")
                    "/test" -> if ("uploads" in req.url.queryParameterNames) {
                        assertTrue(++sessions <= 2)
                        req.reply("<Init><UploadId>id-$sessions</UploadId></Init>")
                    } else {
                        assertEquals("id-$sessions", req.url.queryParameter("uploadId"))
                        req.missingUpload(code)
                    }
                    else -> error(req.url.encodedPath)
                }
            }
            val task = Transfer(upload = true, node = api.uploadNode("/", "up.txt", file.length()), local = file.path)
            val failure = assertThrows(IOException::class.java) {
                Upload115(api).upload(task, {}) { saved, _ -> checkpoint = saved }
            }
            assertTrue(failure.message.orEmpty().contains(code))
            assertEquals(if (code == "NoSuchUpload") 2 else 1, sessions)
            assertEquals(code != "NoSuchUpload", JSONObject(checkpoint).has("uploadId"))
        }
    }

    @Test fun nestedAccountAndRangeCheckCanCompleteInstantUpload() {
        val file = temp.newFile().apply { writeText("test byte range") }
        val sha = Upload115.digestFile(file, {})
        var rounds = 0
        var listings = 0
        val api = api { req ->
            when (req.url.encodedPath) {
                "/files/uploadinfo" -> req.reply("""{"state":true,"data":{"user_id":123,"userkey":"test-key"}}""")
                "/4.0/initupload.php" -> {
                    assertFalse(req.url.queryParameter("k_ec").isNullOrBlank())
                    if (++rounds == 1) req.reply("""{"status":7,"statuscode":701,"sign_key":"check","sign_check":"2-7"}""", true)
                    else req.reply("""{"status":2,"statuscode":0,"pickcode":"instant"}""", true)
                }
                "/files" -> {
                    assertEquals("42", req.url.queryParameter("cid"))
                    if (++listings == 1) req.reply("""{"state":true,"data":[]}""")
                    else req.reply("""{"state":true,"data":[{"fid":"43","n":"测试 文件.txt","s":${file.length()},"sha":"$sha"}]}""")
                }
                else -> error(req.url.encodedPath)
            }
        }
        val node = api.uploadNode("/41/42", "测试 文件.txt", file.length())
        Upload115(api).upload(Transfer(upload = true, node = node, local = file.path), {}) { _, _ -> }
        assertEquals(2, rounds)
        assertEquals(2, listings)
    }

    @Test fun newUploadSkipsListingPartsAndResumesWithStoredCheckpoint() {
        val file = multipartFile()
        val sha = Upload115.digestFile(file, {})
        var puts = 0
        var finished = false
        var checkpoint = ""
        val api = api { req ->
            when (req.url.encodedPath) {
                "/files/uploadinfo" -> req.reply("""{"user_id":123,"userkey":"test-key"}""")
                "/4.0/initupload.php" -> req.reply("""{"status":1,"bucket":"test-upload","object":"folder/test","callback":{"callback":"{}","callback_var":"{\"x:pick_code\":\"pick\"}"}}""", true)
                "/3.0/gettoken.php" -> req.reply("""{"StatusCode":"200","AccessKeyID":"key","AccessKeySecret":"test-secret","SecurityToken":"test-token"}""")
                "/3.0/resumeupload.php" -> {
                    assertTrue(Buffer().also { req.body!!.writeTo(it) }.readUtf8().contains("pickcode=pick"))
                    req.reply("""{"state":true}""")
                }
                "/folder/test" -> {
                    assertEquals("test-upload.oss-cn-shenzhen.aliyuncs.com", req.url.host)
                    assertTrue(req.header("Authorization")!!.startsWith("OSS key:"))
                    if ("uploads" !in req.url.queryParameterNames) {
                        assertEquals("up+/=", req.url.queryParameter("uploadId"))
                    }
                    when {
                        "uploads" in req.url.queryParameterNames -> {
                            val params = "sequential&uploads&x-oss-enable-sha1"
                            assertEquals(params, req.url.encodedQuery)
                            val signature = Upload115.sign(
                                "test-secret",
                                "POST\n\napplication/octet-stream\n${req.header("Date")}\n" +
                                    "x-oss-security-token:test-token\n/test-upload/folder/test?$params",
                            )
                            assertEquals("OSS key:$signature", req.header("Authorization"))
                            req.reply("<Init><UploadId>\n up+/= \n</UploadId></Init>")
                        }
                        req.method == "GET" -> {
                            assertEquals(1, puts)
                            req.reply("<Parts><Part><PartNumber>1</PartNumber><ETag>part</ETag><Size>${file.length()}</Size></Part></Parts>")
                        }
                        req.method == "PUT" -> {
                            puts++
                            assertArrayEquals(file.readBytes(), Buffer().also { req.body!!.writeTo(it) }.readByteArray())
                            req.reply("", etag = "part")
                        }
                        else -> {
                            assertNotNull(req.header("x-oss-callback"))
                            finished = true
                            req.reply("""{"state":true}""")
                        }
                    }
                }
                "/files" -> if (finished) req.reply("""{"state":true,"data":[{"fid":"6","n":"up.txt","sha":"$sha","s":${file.length()}}]}""")
                    else req.reply("""{"state":true,"data":[]}""")
                else -> error(req.url.encodedPath)
            }
        }
        val task = Transfer(upload = true, node = api.uploadNode("/", "up.txt", file.length()), local = file.path)
        assertThrows(InterruptedIOException::class.java) {
            Upload115(api).upload(task, {}) { state, done ->
                checkpoint = state
                if (done > 0) throw InterruptedIOException("pause")
            }
        }
        assertFalse(checkpoint.contains("test-secret"))
        assertEquals("up+/=", JSONObject(checkpoint).getString("uploadId"))
        Upload115(api).upload(task.copy(uploadId = checkpoint), {}) { _, _ -> }
        assertTrue(finished)
        assertEquals(1, puts)
    }

    @Test fun initializationErrorIncludesProviderCodeAndReason() {
        val file = temp.newFile().apply { writeText("test") }
        val api = api { req ->
            if (req.url.encodedPath == "/files/uploadinfo") req.reply("""{"user_id":123,"userkey":"test-key"}""")
            else req.reply("""{"status":0,"statuscode":413,"statusmsg":"超过上传大小限制"}""")
        }
        val task = Transfer(upload = true, node = api.uploadNode("/", "up.txt", file.length()), local = file.path)
        val failure = assertThrows(IOException::class.java) { Upload115(api).upload(task, {}) { _, _ -> } }
        assertTrue(failure.message.orEmpty().contains("413"))
        assertTrue(failure.message.orEmpty().contains("超过上传大小限制"))
    }
}
