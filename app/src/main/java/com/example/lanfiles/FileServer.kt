package com.example.lanfiles

import android.os.Environment
import fi.iki.elonen.NanoHTTPD
import java.io.*
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*

class FileServer(port: Int) : NanoHTTPD(port) {

    private val rootDir: File = Environment.getExternalStorageDirectory()

    override fun serve(session: IHTTPSession): Response {
        val uri = URLDecoder.decode(session.uri, "UTF-8")
        val targetFile = File(rootDir, uri).canonicalFile

        if (!targetFile.path.startsWith(rootDir.canonicalPath)) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "禁止访问")
        }

        // 1. 处理 POST：多文件批量上传 / 新建文件夹
        if (session.method == Method.POST) {
            val files = HashMap<String, String>()
            return try {
                session.parseBody(files)
                val params = session.parameters

                // 新建文件夹
                val newFolderName = params["mkdir"]?.firstOrNull()?.trim()
                if (!newFolderName.isNullOrEmpty()) {
                    val safeName = newFolderName.replace(Regex("[/\\\\:*?\"<>|]"), "_")
                    File(targetFile, safeName).mkdirs()
                    return redirectTo(uri)
                }

                // 多文件批量上传（NanoHTTPD 会把多文件 key 命名为 files、files1、files2...）
                for ((key, tmpPath) in files) {
                    val origName = params[key]?.firstOrNull() ?: continue
                    val destFile = File(targetFile, File(origName).name)
                    File(tmpPath).copyTo(destFile, overwrite = true)
                }
                redirectTo(uri)
            } catch (e: Exception) {
                newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "操作失败: ${e.message}")
            }
        }

        // 2. 处理删除文件/文件夹
        val delName = session.parameters["delete"]?.firstOrNull()
        if (!delName.isNullOrEmpty()) {
            val fileToDelete = File(targetFile, delName).canonicalFile
            if (fileToDelete.exists() && fileToDelete.path.startsWith(rootDir.canonicalPath)) {
                fileToDelete.deleteRecursively()
            }
            return redirectTo(uri)
        }

        // 3. 文件下载
        if (targetFile.isFile) {
            val fis = FileInputStream(targetFile)
            val res = newFixedLengthResponse(Response.Status.OK, "application/octet-stream", fis, targetFile.length())
            val encodedName = URLEncoder.encode(targetFile.name, "UTF-8").replace("+", "%20")
            res.addHeader("Content-Disposition", "attachment; filename*=UTF-8''$encodedName")
            return res
        }

        // 4. 目录浏览页面
        if (targetFile.isDirectory) {
            return renderDirectoryHtml(targetFile, uri)
        }

        return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "路径不存在")
    }

    private fun renderDirectoryHtml(dir: File, uri: String): Response {
        val sb = StringBuilder()
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val normalizedUri = if (uri.endsWith("/")) uri else "$uri/"

        sb.append("""
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>局域网文件管理 - $normalizedUri</title>
                <style>
                    body { font-family: system-ui, -apple-system, sans-serif; max-width: 960px; margin: 20px auto; padding: 0 16px; color: #333; }
                    h2 { border-bottom: 1px solid #eee; padding-bottom: 10px; word-break: break-all; }
                    .toolbar { display: flex; flex-wrap: wrap; gap: 12px; background: #f5f7fa; padding: 14px; border-radius: 8px; margin-bottom: 20px; align-items: center; }
                    .toolbar form { display: flex; gap: 8px; align-items: center; }
                    input[type="text"] { padding: 6px 10px; border: 1px solid #ccc; border-radius: 4px; }
                    button { padding: 6px 14px; background: #1976D2; color: #fff; border: none; border-radius: 4px; cursor: pointer; }
                    button:hover { background: #1565C0; }
                    table { width: 100%; border-collapse: collapse; }
                    th, td { padding: 10px 8px; border-bottom: 1px solid #eee; text-align: left; }
                    a { color: #1976D2; text-decoration: none; }
                    a:hover { text-decoration: underline; }
                    .del { color: #d32f2f; font-size: 13px; }
                </style>
            </head>
            <body>
                <h2>当前路径：$normalizedUri</h2>
                <div class="toolbar">
                    <form method="post" enctype="multipart/form-data">
                        <input type="file" name="files" multiple required />
                        <button type="submit">批量上传</button>
                    </form>
                    <form method="post">
                        <input type="text" name="mkdir" placeholder="新文件夹名称" required />
                        <button type="submit">新建文件夹</button>
                    </form>
                </div>
                <table>
                    <tr><th>名称</th><th>大小</th><th>修改时间</th><th>操作</th></tr>
        """.trimIndent())

        if (normalizedUri != "/") {
            val parentUri = normalizedUri.dropLast(1).substringBeforeLast("/") + "/"
            sb.append("<tr><td colspan='4'><a href='$parentUri'>📁 .. (返回上一级)</a></td></tr>")
        }

        val list = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
        for (f in list) {
            val icon = if (f.isDirectory) "📁" else "📄"
            val encodedName = URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")
            val link = "$normalizedUri$encodedName${if (f.isDirectory) "/" else ""}"
            val size = if (f.isDirectory) "-" else formatSize(f.length())
            val time = sdf.format(Date(f.lastModified()))
            sb.append("""
                <tr>
                    <td><a href="$link">$icon ${f.name}</a></td>
                    <td>$size</td>
                    <td>$time</td>
                    <td><a class="del" href="?delete=$encodedName" onclick="return confirm('确定删除 ${f.name} 吗？')">删除</a></td>
                </tr>
            """.trimIndent())
        }

        sb.append("</table></body></html>")
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", sb.toString())
    }

    private fun redirectTo(uri: String): Response {
        val res = newFixedLengthResponse(Response.Status.REDIRECT, MIME_PLAINTEXT, "")
        res.addHeader("Location", uri)
        return res
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format("%.1f MB", mb)
        return String.format("%.2f GB", mb / 1024.0)
    }
}
