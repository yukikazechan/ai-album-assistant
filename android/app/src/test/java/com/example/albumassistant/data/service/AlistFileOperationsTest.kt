package com.example.albumassistant.data.service

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class AlistFileOperationsTest {
    private val ok = """{"code":200,"data":null}"""
    private val found = """{"code":200,"data":{"content":[{"name":"照片.jpg","is_dir":false}]}}"""
    private val empty = """{"code":200,"data":{"content":[]}}"""
    private val queued = """{"code":200,"data":{"tasks":[{"id":"t1","state":0}]}}"""
    private fun operation(replies: List<String>, calls: MutableList<Request>, polls: Int = 4): AlistFileOperations {
        val queue = java.util.ArrayDeque(replies)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls.add(request)
            check(queue.isNotEmpty()) { "Unexpected request: ${request.url}" }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(queue.removeFirst().toResponseBody()).build()
        }.build()
        return AlistFileOperations(client, pollDelayMs = 0, maxPolls = polls)
    }
    @Test fun copySendsNormalizedPathsAndVerifiesDestination() = runBlocking {
        val calls = mutableListOf<Request>()
        assertTrue(operation(listOf(ok, ok, found), calls).transfer("https://alist.test", "token", "alist://盘/来源/", "/盘/目标/", "照片.jpg", false))
        val body = Buffer().also { calls[1].body!!.writeTo(it) }.readUtf8()
        val json = JsonParser().parse(body).asJsonObject
        assertEquals("/盘/来源", json["src_dir"].asString)
        assertEquals("/盘/目标", json["dst_dir"].asString)
        assertEquals("token", calls[1].header("Authorization"))
        assertEquals("/api/fs/copy", calls[1].url.encodedPath)
        assertEquals("/api/fs/list", calls.last().url.encodedPath)
    }
    @Test fun moveChecksBothDestinationAndSource() = runBlocking {
        val calls = mutableListOf<Request>()
        assertTrue(operation(listOf(ok,ok,found,empty), calls).transfer("https://alist.test",null,"/源","/目标","照片.jpg",true))
        assertEquals("/api/fs/move",calls[1].url.encodedPath)
        assertEquals(4,calls.size)
    }
    @Test fun waitsForRemoteCopyTask() = runBlocking {
        val calls=mutableListOf<Request>()
        val running="""{"code":200,"data":{"state":1}}"""
        val done="""{"code":200,"data":{"state":2}}"""
        assertTrue(operation(listOf(ok,queued,running,done,found),calls).transfer("https://alist.test",null,"/源","/目标","照片.jpg",false))
        assertEquals(2,calls.count { it.url.encodedPath == "/api/task/copy/info" })
        assertEquals("t1",calls[2].url.queryParameter("tid"))
    }
    @Test fun permissionFailureIsNotHidden() = runBlocking {
        val calls=mutableListOf<Request>()
        try {
            operation(listOf(ok,"""{"code":403,"message":"permission denied"}"""),calls).transfer("https://alist.test",null,"/源","/目标","照片.jpg",false)
            fail("expected error")
        } catch(e:IOException) { assertTrue(e.message!!.contains("permission denied")) }
    }
    @Test fun failedTaskNeverReportsSuccess() = runBlocking {
        val calls=mutableListOf<Request>()
        val failed="""{"code":200,"data":{"state":7,"error":"driver failed"}}"""
        try {
            operation(listOf(ok,queued,failed),calls).transfer("https://alist.test",null,"/源","/目标","照片.jpg",false)
            fail("expected error")
        } catch(e:IOException) { assertTrue(e.message!!.contains("driver failed")) }
    }
    @Test fun acceptedRequestWithoutDestinationIsNotSuccess() = runBlocking {
        try {
            operation(listOf(ok,ok,empty),mutableListOf()).transfer("https://alist.test",null,"/源","/目标","照片.jpg",false)
            fail("expected error")
        } catch(e:IOException) { assertTrue(e.message!!.contains("未找到")) }
    }
    @Test fun existingDirectoryIsAllowedOnlyAfterVerification() = runBlocking {
        val exists="""{"code":500,"message":"exists"}"""
        val directory="""{"code":200,"data":{"is_dir":true}}"""
        assertTrue(operation(listOf(exists,directory,ok,found),mutableListOf()).transfer("https://alist.test",null,"/源","/目标","照片.jpg",false))
    }
    @Test fun pendingTaskTimesOutWithoutSuccess() = runBlocking {
        val running="""{"code":200,"data":{"state":1}}"""
        try {
            operation(listOf(ok,queued,running),mutableListOf(),polls=1).transfer("https://alist.test",null,"/源","/目标","照片.jpg",false)
            fail("expected error")
        } catch(e:IOException) { assertTrue(e.message!!.contains("尚未完成")) }
    }
    @Test fun moveWithSourceStillPresentIsNotComplete() = runBlocking {
        try {
            operation(listOf(ok,ok,found,found),mutableListOf()).transfer("https://alist.test",null,"/源","/目标","照片.jpg",true)
            fail("expected error")
        } catch(e:IOException) { assertTrue(e.message!!.contains("源文件仍存在")) }
    }
    @Test fun mkdirFailureStopsBeforeTransfer() = runBlocking {
        val calls = mutableListOf<Request>()
        val denied = """{"code":403,"message":"mkdir denied"}"""
        try {
            operation(listOf(denied,denied),calls).transfer("https://alist.test",null,"/源","/目标","照片.jpg",false)
            fail("expected error")
        } catch(e:IOException) { assertTrue(e.message!!.contains("mkdir denied")) }
        assertFalse(calls.any { it.url.encodedPath == "/api/fs/copy" })
    }
    @Test fun outputPreparationUsesCurrentDirectoryOnceForAllNestedPhotos() = runBlocking {
        val calls = mutableListOf<Request>()
        operation(listOf(ok),calls).prepareOutputDirectories("https://alist.test", null,
            listOf("alist://盘/照片/子目录/a.jpg", "alist://盘/照片/b.jpg"), "/分类测试", "alist://盘/照片")
        val json = JsonParser().parse(Buffer().also { calls.single().body!!.writeTo(it) }.readUtf8()).asJsonObject
        assertEquals("/盘/照片/分类测试", json["path"].asString)
        assertEquals("/api/fs/mkdir", calls.single().url.encodedPath)
    }
    @Test fun missingStorageStopsPreparationWithActionableError() = runBlocking {
        val calls = mutableListOf<Request>()
        val missing = """{"code":500,"message":"failed get storage: storage not found; rawPath: /分类测试"}"""
        try {
            operation(listOf(missing),calls).prepareOutputDirectories("https://alist.test",null,
                listOf("alist://a.jpg"),"/分类测试","alist://")
            fail("expected error")
        } catch(e:IOException) {
            assertTrue(e.message!!.contains("尚未开始分析"))
            assertTrue(e.message!!.contains("请先在相册中进入"))
            assertTrue(e.message!!.contains("storage not found"))
        }
        assertEquals(1,calls.size)
    }
    @Test fun outputPreparationIgnoresLocalPhotos() = runBlocking {
        val calls = mutableListOf<Request>()
        operation(emptyList(),calls).prepareOutputDirectories("",null,listOf("/storage/a.jpg"),"分类测试")
        assertTrue(calls.isEmpty())
    }
    @Test fun legacyTaskWithoutBrowseContextUsesSourceDirectories() = runBlocking {
        val calls = mutableListOf<Request>()
        operation(listOf(ok,ok),calls).prepareOutputDirectories("https://alist.test",null,
            listOf("alist://盘/一/a.jpg","alist://盘/二/b.jpg"),"/分类测试")
        val roots = calls.map { JsonParser().parse(Buffer().also { buffer -> it.body!!.writeTo(buffer) }.readUtf8()).asJsonObject["path"].asString }
        assertEquals(listOf("/盘/一/分类测试","/盘/二/分类测试"),roots)
    }

    @Test fun removeDeletesRemoteFileAndConfirmsGone() = runBlocking {
        val calls = mutableListOf<Request>()
        assertTrue(
            operation(listOf(ok, empty), calls).remove(
                server = "https://alist.test",
                token = "tok-del",
                directory = "alist://盘/相册/",
                names = listOf("照片.jpg")
            )
        )
        assertEquals("/api/fs/remove", calls[0].url.encodedPath)
        assertEquals("tok-del", calls[0].header("Authorization"))
        val body = Buffer().also { calls[0].body!!.writeTo(it) }.readUtf8()
        val json = JsonParser().parse(body).asJsonObject
        assertEquals("/盘/相册", json["dir"].asString)
        assertEquals("照片.jpg", json["names"].asJsonArray[0].asString)
        assertEquals("/api/fs/list", calls[1].url.encodedPath)
    }

    @Test fun removeFailsIfItemRemainsAfterApi200() = runBlocking {
        try {
            operation(listOf(ok, found), mutableListOf()).remove(
                server = "https://alist.test",
                token = "tok",
                directory = "/盘/相册",
                names = listOf("照片.jpg")
            )
            fail("expected IOException when file still exists")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("仍在目录中"))
        }
    }

    @Test fun uploadFileStreamsPutWithEncodedFilePathAndVerifies() = runBlocking {
        val tmp = java.io.File.createTempFile("alist_upload_", ".jpg")
        try {
            tmp.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4))
            val calls = mutableListOf<Request>()
            val uploadQueued = """{"code":200,"data":{"task":{"id":"up1","state":0}}}"""
            val uploadDone = """{"code":200,"data":{"state":2}}"""
            assertTrue(
                operation(listOf(ok, uploadQueued, uploadDone, found), calls).uploadFile(
                    server = "https://alist.test",
                    token = "tok-up",
                    remoteDir = "alist://网盘/备份/",
                    localFile = tmp,
                    remoteName = "照片.jpg"
                )
            )
            assertEquals("/api/fs/mkdir", calls[0].url.encodedPath)
            assertEquals("PUT", calls[1].method)
            assertEquals("/api/fs/put", calls[1].url.encodedPath)
            assertEquals("tok-up", calls[1].header("Authorization"))
            val encodedPath = calls[1].header("File-Path") ?: ""
            assertTrue("File-Path should be URL-encoded UTF-8", encodedPath.startsWith("/") && !encodedPath.contains("照"))
            assertEquals("false", calls[1].header("As-Task"))
            assertEquals("/api/task/upload/info", calls[2].url.encodedPath)
            assertEquals("up1", calls[2].url.queryParameter("tid"))
            assertEquals("/api/fs/list", calls[3].url.encodedPath)
        } finally {
            tmp.delete()
        }
    }
}
