package com.example.albumassistant.data.utils

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.DataOutputStream
import java.io.File

object RootUtils {
    private const val TAG = "RootUtils"
    private const val PREFS_NAME = "root_config"
    private const val KEY_ROOT_ENABLED = "root_enabled"
    
    private var prefs: SharedPreferences? = null
    
    // 用户是否启用了 Root 模式（由设置页面控制）
    var isRootEnabled: Boolean = false
        set(value) {
            field = value
            // 持久化保存
            prefs?.edit()?.putBoolean(KEY_ROOT_ENABLED, value)?.apply()
        }
    
    /**
     * 初始化（在 Application.onCreate 中调用）
     */
    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        isRootEnabled = prefs?.getBoolean(KEY_ROOT_ENABLED, false) ?: false
    }
    
    // 缓存 Root 权限检查结果（避免每次操作都调用 su）
    private var rootPermissionCached: Boolean? = null

    /**
     * 检查是否拥有Root权限（带缓存）
     * 只有用户开启 Root 开关后才会尝试检测
     */
    fun hasRootPermission(): Boolean {
        if (!isRootEnabled) return false
        rootPermissionCached?.let { return it }
        val result = execRootCmdSilent("echo root")
        rootPermissionCached = result
        return result
    }
    
    /**
     * 清除缓存，重新检测 Root
     */
    fun clearCache() {
        rootPermissionCached = null
    }

    /**
     * 执行Root命令
     */
    fun execRootCmd(cmd: String): String {
        return try {
            val process = Runtime.getRuntime().exec("su")
            val os = DataOutputStream(process.outputStream)
            os.writeBytes("$cmd\n")
            os.writeBytes("exit\n")
            os.flush()
            
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor()
            output
        } catch (e: Exception) {
            Log.e(TAG, "Root command failed: $cmd", e)
            ""
        }
    }
    
    private fun execRootCmdSilent(cmd: String): Boolean {
        return try {
            val process = Runtime.getRuntime().exec("su")
            val os = DataOutputStream(process.outputStream)
            os.writeBytes("$cmd\n")
            os.writeBytes("exit\n")
            os.flush()
            process.waitFor() == 0
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 通过 ls -1 获取目录列表
     */
    fun listFiles(path: String): List<String> {
        val output = execRootCmd("ls -1 \"$path\"")
        if (output.isBlank()) return emptyList()
        
        return output.trim().split("\n").filter { it.isNotBlank() }
    }
    
    /**
     * 检查文件/目录是否存在
     */
    fun fileExists(path: String): Boolean {
        val result = execRootCmd("if [ -e \"$path\" ]; then echo 1; else echo 0; fi")
        return result.trim() == "1"
    }
    
    /**
     * 检查是否是目录
     */
    fun isDirectory(path: String): Boolean {
         val result = execRootCmd("if [ -d \"$path\" ]; then echo 1; else echo 0; fi")
         return result.trim() == "1"
    }

    /**
     * 通过 Root 权限读取文件字节（用于受限目录）
     */
    fun readFileBytes(path: String): ByteArray? {
        return try {
            val process = Runtime.getRuntime().exec("su")
            val os = DataOutputStream(process.outputStream)
            os.writeBytes("cat \"$path\"\n")
            os.writeBytes("exit\n")
            os.flush()

            val bytes = process.inputStream.readBytes()
            process.waitFor()
            if (bytes.isNotEmpty()) bytes else null
        } catch (e: Exception) {
            Log.e(TAG, "Root readFileBytes failed: $path", e)
            null
        }
    }

    /**
     * 获取文件大小
     */
    fun getFileSize(path: String): Long {
        val result = execRootCmd("stat -c %s \"$path\" 2>/dev/null || wc -c < \"$path\"")
        return result.trim().toLongOrNull() ?: 0L
    }

    /**
     * 获取文件修改时间 (epoch millis)
     */
    fun getFileModified(path: String): Long {
        val result = execRootCmd("stat -c %Y \"$path\" 2>/dev/null")
        return (result.trim().toLongOrNull() ?: 0L) * 1000L
    }
    
    /**
     * 通过 Root 复制文件
     */
    fun copyFile(src: String, dst: String): Boolean {
        return execRootCmdSilent("cp -f \"$src\" \"$dst\"")
    }
    
    /**
     * 通过 Root 移动文件
     */
    fun moveFile(src: String, dst: String): Boolean {
        return execRootCmdSilent("mv -f \"$src\" \"$dst\"")
    }
    
    /**
     * 通过 Root 创建目录（递归）
     */
    fun mkdirs(path: String): Boolean {
        return execRootCmdSilent("mkdir -p \"$path\"")
    }
    
    /**
     * 通过 Root 删除文件/目录
     */
    fun deleteFile(path: String): Boolean {
        return execRootCmdSilent("rm -rf \"$path\"")
    }
}
