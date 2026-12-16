// 在模擬器或接上 USB 的手機上，測已安裝的 APK。node tests/device.mjs <apk>（需要 Node 22 與 adb）
import { execFileSync } from "node:child_process";
import { mkdirSync, writeFileSync } from "node:fs";
const PKG = "org.jiuhua.huahua", ACT = PKG + "/.MainActivity", TILE = PKG + "/.CatchTile", apk = process.argv[2], results = [];
const adb = (...a) => execFileSync("adb", a, { encoding: "utf8", maxBuffer: 1e8, timeout: 60000 }), sh = c => adb("shell", c).trim();
const sleep = ms => new Promise(r => setTimeout(r, ms)), J = JSON.stringify;
mkdirSync("shots", { recursive: true });
const shot = n => writeFileSync(`shots/${n}.png`, execFileSync("adb", ["exec-out", "screencap", "-p"], { maxBuffer: 1e8, timeout: 60000 }));
const ok = (c, name, more = "") => { results.push([!!c, name]); console.log(c ? "ok  " : "FAIL", name, c ? "" : more); };
async function until(f, t = 20000) { const end = Date.now() + t; let v; do { try { v = await f(); if (v) return v; } catch { } await sleep(400); } while (Date.now() < end); return v; }
const front = () => (sh("dumpsys activity activities | grep -E 'ResumedActivity' | head -3").match(/u0 ([\w.]+)\//) || [])[1];
async function js(expr) {                       // 透過 WebView 的偵錯接口執行
  const pid = sh("pidof " + PKG); adb("forward", "tcp:9333", "localabstract:webview_devtools_remote_" + pid);
  const pages = await (await fetch("http://127.0.0.1:9333/json")).json(), ws = new WebSocket(pages.find(p => p.type === "page").webSocketDebuggerUrl);
  return new Promise((yes, no) => { const t = setTimeout(() => { ws.close(); no(Error("js 逾時")); }, 10000);
    ws.onerror = () => { clearTimeout(t); no(Error("連不上 WebView")); };
    ws.onopen = () => ws.send(J({ id: 1, method: "Runtime.evaluate", params: { expression: expr, returnByValue: true, awaitPromise: true } }));
    ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id !== 1) return; clearTimeout(t); ws.close(); const r = d.result; r.exceptionDetails ? no(Error(J(r.exceptionDetails))) : yes(r.result.value); }; });
}
const state = async () => JSON.parse(await js("Shell.load()")), body = () => js("document.body.innerText");
const press = t => js(`(()=>{const b=[...document.querySelectorAll("button")].find(b=>b.textContent===${J(t)});if(!b)throw Error("沒有按鈕 "+${J(t)});b.click();return true})()`);
const type = (id, v) => js(`(()=>{const e=document.getElementById(${J(id)});e.value=${J(v)};e.dispatchEvent(new Event("input"));e.dispatchEvent(new Event("change"));return true})()`);
const focus = () => sh("dumpsys window | grep mCurrentFocus").replace(/\s+/g, " ");
const open = async () => { for (let k = 0; k < 6; k++) { sh(`am start -n ${ACT}`); if (await until(async () => focus().includes(PKG) && (await body()), 8000)) return; } throw Error("開不起來：" + focus()); };
const away = async () => { const v = await until(() => { const f = focus(); return /\//.test(f) && !f.includes(PKG); }, 30000); await sleep(1500); return v; };  // 等對方的畫面真的開好
const tile = () => { sh("cmd statusbar expand-settings"); return sleep(1500).then(() => sh("cmd statusbar click-tile " + TILE)); };
async function step(name, f) { try { await f(); } catch (e) { ok(false, name, e.message); } }

console.log("Android", sh("getprop ro.build.version.release"), "SDK", sh("getprop ro.build.version.sdk"), sh("dumpsys webviewupdate | grep 'Current WebView'"));
// 模擬器自己的桌面常因太慢跳出「沒有回應」，會搶走焦點，讓剪貼簿讀不到
sh("settings put global hide_error_dialogs 1"); sh("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS || true"); sh("input keyevent 3");
await until(() => /launcher/i.test(focus()) && !/Not Responding/.test(focus()), 60000); await sleep(5000); console.log("     起始畫面", focus());
adb("install", "-r", apk); sh("input keyevent 82"); sh("logcat -c");
const perms = sh(`dumpsys package ${PKG}`); ok(!/android\.permission\.INTERNET/.test(perms), "沒有網路權限");
await step("開啟", async () => { await open(); ok((await body()).includes("今天要完成什麼"), "安裝後能開啟"); shot("1_首頁"); });
await step("設定", async () => { await press("設定"); await js(`[...document.querySelectorAll("button")].find(b=>b.textContent.startsWith("喬治")).click()`); await type("link", "https://example.com/c/george"); await press("返回");
  await js(`[...document.querySelectorAll("button")].find(b=>b.textContent.startsWith("米妮")).click()`); await type("link", "https://example.com/c/minnie"); ok((await state()).mates.filter(m => m.link).length === 2, "記住兩位夥伴的對話連結"); ok(Array.isArray(JSON.parse(await js("Shell.apps()"))), "列得出手機上的 App"); await press("返回"); await press("返回"); });
await step("交棒", async () => { await press("開始一件事"); await type("goal", "寫招生貼文"); await press("喬治"); await press("米妮"); await press("喬治"); await press("開始接力"); shot("2_第一棒"); await press("交給喬治");
  ok(await away(), "交棒後離開花花，打開對話連結", "目前在 " + front()); await sleep(1500); shot("3_打開連結"); console.log("     打開的是", front()); });
await step("下拉面板", async () => { await open(); let good = 0; const log = [];
  for (let k = 0; k < 8; k++) {   // 連續交棒，確認內容每次都還在剪貼簿
    if (k) { await press("再交給喬治一次"); await away(); await sleep(k * 300); await open(); }
    const t0 = Date.now(); let c; do { c = await js("Shell.paste()"); if (!c) await sleep(250); } while (!c && Date.now() - t0 < 5000);
    if (c.includes("寫招生貼文")) good++; log.push(`${Date.now() - t0}ms/${c.length}字`); }
  console.log("     剪貼簿", log.join(" ")); ok(good === 8, "連續交棒 8 次，內容都在剪貼簿", `只有 ${good} 次`);
  await js(`Shell.copy("喬治的初稿")`); sh("cmd statusbar add-tile " + TILE); sh("input keyevent 3"); await sleep(1500); await tile();
  const s = await until(async () => { const s = await state(); return s.runs[0].at === 1 && s; }); ok(s && s.runs[0].legs[0].out === "喬治的初稿", "下拉面板點接棒，收下回答"); ok(await away(), "接著自動打開下一位的對話", "目前在 " + front()); ok(!!(await state()).runs[0].legs[1].sentAt, "下一棒已交出"); });
await step("分享", async () => { sh(`am start -a android.intent.action.SEND -t text/plain -n ${ACT} --es android.intent.extra.TEXT '米妮潤飾版'`); ok(await until(async () => (await state()).runs[0].at === 2), "從分享接回第二棒"); await sleep(800); shot("4_第三棒"); });
await step("長文", async () => { await press("交給喬治"); await away(); await open(); const long = "開頭" + "長".repeat(5000) + "結尾"; await js(`Shell.copy("開頭"+"長".repeat(5000)+"結尾")`); await press("接回喬治的回答"); ok((await state()).runs[0].legs[2].out === long, "5,000 字長文頭尾完整"); });
await step("重開", async () => { sh("am force-stop " + PKG); await open(); ok((await state()).runs[0].at === 3 && (await body()).includes("寫招生貼文"), "強制關閉後重開，資料還在"); });
await step("鍵盤與深色", async () => { sh("cmd uimode night yes"); await sleep(2500); await open(); shot("5_深色"); ok(await js(`getComputedStyle(document.body).backgroundColor==="rgb(14, 27, 43)"`), "跟著手機切換深色"); sh("cmd uimode night no"); await sleep(2000); });
await step("返回鍵", async () => { await open(); await press("設定"); sh("input keyevent 4"); ok(await until(async () => (await body()).includes("繼續接力")), "返回鍵回到首頁"); sh("input keyevent 4"); ok(await away(), "首頁再按返回會離開"); });
const crash = sh("logcat -d -b crash | grep -A12 " + PKG + " || true"); ok(!crash, "沒有當機", crash);
const bad = results.filter(r => !r[0]).length; console.log(`\n${results.length - bad}/${results.length} 通過`); process.exit(bad ? 1 : 0);
