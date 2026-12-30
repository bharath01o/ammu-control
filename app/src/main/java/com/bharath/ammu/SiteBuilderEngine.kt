package com.bharath.ammu

import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

data class GeneratedSite(
    val title: String,
    val templateName: String,
    val file: File
)

object SiteBuilderEngine {

    fun generateAndSave(context: Context, prompt: String): GeneratedSite {
        val cleanPrompt = prompt.trim().ifEmpty { "My Custom Page" }
        val low = cleanPrompt.lowercase(Locale.getDefault())
        val templateName: String
        val html: String

        when {
            low.contains("calculator") || low.contains("calc") -> {
                templateName = "Calculator Web App"
                html = buildCalculatorHtml(cleanPrompt)
            }
            low.contains("todo") || low.contains("to-do") || low.contains("task") || low.contains("list") -> {
                templateName = "Task Manager Web App"
                html = buildTodoHtml(cleanPrompt)
            }
            low.contains("portfolio") || low.contains("resume") || low.contains("profile") -> {
                templateName = "Portfolio Website"
                html = buildPortfolioHtml(cleanPrompt)
            }
            else -> {
                templateName = "Modern Landing Page"
                html = buildLandingHtml(cleanPrompt)
            }
        }

        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "ammu-sites")
        dir.mkdirs()
        val slug = cleanPrompt.lowercase(Locale.getDefault())
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(28)
            .ifEmpty { "ammu-site" }
        val outFile = File(dir, "$slug.html")
        outFile.writeText(html, Charsets.UTF_8)
        return GeneratedSite(cleanPrompt, templateName, outFile)
    }

    fun openInBrowser(context: Context, file: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "text/html")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun baseStyle(): String = """
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            font-family: system-ui, -apple-system, sans-serif;
            background: linear-gradient(135deg, #090d16, #111b30, #0d252b);
            color: #f4f7ff;
            min-height: 100vh;
            padding: 24px 18px;
        }
        .wrap { max-width: 720px; margin: 0 auto; }
        .card {
            background: rgba(18, 25, 42, 0.9);
            border: 1px solid #243659;
            border-radius: 20px;
            padding: 24px;
            margin-bottom: 16px;
        }
        h1 { font-size: 1.9rem; margin-bottom: 8px; }
        h2 { font-size: 1.2rem; color: #00d4aa; margin-bottom: 10px; }
        p { color: #9aa8c7; line-height: 1.6; }
        .badge {
            display: inline-block; padding: 4px 12px; border-radius: 999px;
            background: rgba(0,212,170,0.15); color: #00d4aa; font-size: 12px;
            font-weight: 600; margin-bottom: 12px;
        }
        .btn {
            display: inline-block; padding: 12px 20px; border-radius: 12px; border: 0;
            background: linear-gradient(135deg, #5b9bff, #00d4aa); color: #090d16;
            font-weight: 700; cursor: pointer; text-decoration: none; margin-top: 12px;
        }
        input {
            width: 100%; padding: 12px 14px; border-radius: 12px; border: 1px solid #2a3e63;
            background: #0c1220; color: #f4f7ff; font-size: 15px; margin-top: 8px;
        }
        .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 12px; margin-top: 12px; }
        .tile { background: #162036; border: 1px solid #243354; border-radius: 14px; padding: 14px; }
        footer { text-align: center; color: #667494; font-size: 12px; margin-top: 24px; }
    """.trimIndent()

    private fun buildLandingHtml(title: String): String {
        val safe = escape(title.replaceFirstChar { it.uppercase() })
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>$safe</title>
<style>${baseStyle()}</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <span class="badge">Built on-device by ammu</span>
    <h1>$safe</h1>
    <p>A fast, mobile-first web page generated locally with zero API keys or cloud tokens. Edit this HTML file anytime in Acode, Spck Editor, or VS Code and host it on GitHub Pages.</p>
    <a class="btn" href="#features">Explore</a>
  </div>
  <div class="card" id="features">
    <h2>Highlights</h2>
    <div class="grid">
      <div class="tile"><strong>Fast &amp; Offline</strong><p>Single self-contained HTML file with no external dependencies.</p></div>
      <div class="tile"><strong>Mobile Ready</strong><p>Responsive layout designed for Android phones and desktop.</p></div>
      <div class="tile"><strong>Easy to Customize</strong><p>Change colors, text, and sections directly in one file.</p></div>
    </div>
  </div>
  <footer>Generated locally by ammu Control Suite v3.3</footer>
</div>
</body></html>"""
    }

    private fun buildPortfolioHtml(title: String): String {
        val safe = escape(title.replaceFirstChar { it.uppercase() })
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>$safe</title>
<style>${baseStyle()}</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <span class="badge">Portfolio • Built by ammu</span>
    <h1>$safe</h1>
    <p>Developer, creator, and builder. Crafting modern web apps, Android tools, and interactive experiences.</p>
    <a class="btn" href="#projects">View Projects</a>
  </div>
  <div class="card" id="projects">
    <h2>Featured Work</h2>
    <div class="grid">
      <div class="tile"><strong>Project One</strong><p>Add your first live project description and link here.</p></div>
      <div class="tile"><strong>Project Two</strong><p>Showcase an Android app or GitHub Pages site here.</p></div>
      <div class="tile"><strong>Project Three</strong><p>Highlight creative work, tools, or open-source code.</p></div>
    </div>
  </div>
  <div class="card">
    <h2>Contact</h2>
    <p>Add your email, GitHub profile, or LinkedIn link here.</p>
  </div>
  <footer>Generated locally by ammu Control Suite v3.3</footer>
</div>
</body></html>"""
    }

    private fun buildCalculatorHtml(title: String): String {
        val safe = escape(title.replaceFirstChar { it.uppercase() })
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>$safe</title>
<style>
${baseStyle()}
.display { width:100%; padding:18px; font-size:28px; text-align:right; border-radius:14px; background:#0c1220; border:1px solid #2a3e63; color:#00d4aa; margin-bottom:12px; }
.keys { display:grid; grid-template-columns:repeat(4,1fr); gap:10px; }
.key { padding:18px 0; border-radius:14px; border:1px solid #243354; background:#162036; color:#f4f7ff; font-size:18px; font-weight:600; cursor:pointer; }
.op { color:#5b9bff; }
.eq { background:linear-gradient(135deg,#5b9bff,#00d4aa); color:#090d16; grid-column:span 2; }
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <span class="badge">Web App • Built by ammu</span>
    <h1>$safe</h1>
    <input id="d" class="display" value="0" readonly>
    <div class="keys">
      <button class="key op" onclick="clr()">C</button>
      <button class="key op" onclick="del()">⌫</button>
      <button class="key op" onclick="add('%')">%</button>
      <button class="key op" onclick="add('/')">÷</button>
      <button class="key" onclick="add('7')">7</button>
      <button class="key" onclick="add('8')">8</button>
      <button class="key" onclick="add('9')">9</button>
      <button class="key op" onclick="add('*')">×</button>
      <button class="key" onclick="add('4')">4</button>
      <button class="key" onclick="add('5')">5</button>
      <button class="key" onclick="add('6')">6</button>
      <button class="key op" onclick="add('-')">−</button>
      <button class="key" onclick="add('1')">1</button>
      <button class="key" onclick="add('2')">2</button>
      <button class="key" onclick="add('3')">3</button>
      <button class="key op" onclick="add('+')">+</button>
      <button class="key" onclick="add('0')">0</button>
      <button class="key" onclick="add('.')">.</button>
      <button class="key eq" onclick="calc()">=</button>
    </div>
  </div>
</div>
<script>
const d = document.getElementById('d');
function add(v) { d.value = d.value === '0' ? v : d.value + v; }
function clr() { d.value = '0'; }
function del() { d.value = d.value.length > 1 ? d.value.slice(0,-1) : '0'; }
function calc() {
  try { d.value = String(Function('"use strict";return (' + d.value + ')')()); }
  catch (e) { d.value = 'Error'; }
}
</script>
</body></html>"""
    }

    private fun buildTodoHtml(title: String): String {
        val safe = escape(title.replaceFirstChar { it.uppercase() })
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>$safe</title>
<style>
${baseStyle()}
.row { display:flex; gap:8px; margin-top:8px; }
.row input { margin-top:0; flex:1; }
.row button { margin-top:0; }
ul { list-style:none; margin-top:16px; }
li { display:flex; justify-content:space-between; align-items:center; background:#162036; border:1px solid #243354; border-radius:12px; padding:12px 14px; margin-bottom:8px; }
.done { text-decoration:line-through; color:#667494; }
.rm { background:none; border:0; color:#ff6b8a; font-size:18px; cursor:pointer; }
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <span class="badge">Task App • Built by ammu</span>
    <h1>$safe</h1>
    <div class="row">
      <input id="inp" placeholder="Add a task...">
      <button class="btn" onclick="addTask()">Add</button>
    </div>
    <ul id="list"></ul>
  </div>
</div>
<script>
let tasks = JSON.parse(localStorage.getItem('ammu_tasks') || '[]');
function save() { localStorage.setItem('ammu_tasks', JSON.stringify(tasks)); render(); }
function addTask() {
  const inp = document.getElementById('inp');
  if (!inp.value.trim()) return;
  tasks.unshift({ text: inp.value.trim(), done: false });
  inp.value = '';
  save();
}
function render() {
  const ul = document.getElementById('list');
  ul.innerHTML = '';
  tasks.forEach((t, i) => {
    const li = document.createElement('li');
    const span = document.createElement('span');
    span.textContent = t.text;
    if (t.done) span.className = 'done';
    span.onclick = () => { tasks[i].done = !tasks[i].done; save(); };
    const rm = document.createElement('button');
    rm.className = 'rm';
    rm.textContent = '×';
    rm.onclick = () => { tasks.splice(i, 1); save(); };
    li.append(span, rm);
    ul.append(li);
  });
}
render();
</script>
</body></html>"""
    }
}
