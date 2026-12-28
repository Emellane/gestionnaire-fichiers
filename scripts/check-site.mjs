#!/usr/bin/env node
/*
 * Static checks for the showcase site in docs/ (no dependencies).
 *
 *   node scripts/check-site.mjs [--apk path/to/gestionnaire-1.7.apk]
 *
 * Verifies links and anchors, unique ids, English/French parity, the static
 * live region, JSON-LD, and that the release facts repeated across both pages
 * (version, APK size, SHA-256) agree with each other and, when available, with
 * the built APK in dist/.
 */
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const docs = path.join(root, "docs");
const pages = {
  en: { file: path.join(docs, "index.html"), dir: docs },
  fr: { file: path.join(docs, "fr", "index.html"), dir: path.join(docs, "fr") },
};

const errors = [];
const notes = [];
let checks = 0;

function check(condition, message) {
  checks += 1;
  if (!condition) errors.push(message);
  return condition;
}

function read(page) {
  return fs.readFileSync(page.file, "utf8");
}

const html = { en: read(pages.en), fr: read(pages.fr) };
const ids = {};
const anchors = {};

for (const [lang, page] of Object.entries(pages)) {
  const src = html[lang];

  // --- ids and in-page anchors ---
  const idList = [...src.matchAll(/\sid="([^"]+)"/g)].map((m) => m[1]);
  const duplicates = idList.filter((id, i) => idList.indexOf(id) !== i);
  ids[lang] = new Set(idList);
  anchors[lang] = [...src.matchAll(/href="#([^"]+)"/g)].map((m) => m[1]);
  const missing = [...new Set(anchors[lang].filter((a) => !ids[lang].has(a)))];
  check(duplicates.length === 0, `${lang}: duplicate ids: ${[...new Set(duplicates)].join(", ")}`);
  check(missing.length === 0, `${lang}: anchors without target: ${missing.join(", ")}`);
  check(idList.length > 0, `${lang}: no ids found`);

  // --- local files (pages, screenshots, srcset candidates, lightbox targets, stylesheet, script, icons) ---
  const refs = [...src.matchAll(/\s(?:href|src)="([^"]+)"/g)].map((m) => m[1]);
  const srcsetRefs = [...src.matchAll(/\ssrcset="([^"]+)"/g)].flatMap((m) =>
    m[1].split(",").map((candidate) => candidate.trim().split(/\s+/)[0]).filter(Boolean));
  const shotRefs = [...src.matchAll(/\sdata-shot="([^"]+)"/g)].map((m) => m[1]);
  const external = refs.filter((r) => /^https?:\/\//.test(r));
  const isLocalRef = (r) => !/^(?:https?:|mailto:|data:|tel:)/.test(r) && !r.startsWith("#");
  const local = [...refs.filter(isLocalRef), ...srcsetRefs, ...shotRefs];
  const broken = [];
  for (const ref of local) {
    const clean = ref.split("#")[0].split("?")[0];
    if (!clean) continue;
    const target = path.resolve(page.dir, decodeURIComponent(clean));
    if (!fs.existsSync(target)) broken.push(ref);
    else if (!clean.endsWith("/") && !fs.statSync(target).isFile()) broken.push(ref);
  }
  check(broken.length === 0, `${lang}: missing local files: ${broken.join(", ")}`);

  // --- responsive screenshots: WebP srcset + sizes on all 9 images, 1080w lightbox targets ---
  const imgTags = [...src.matchAll(/<img\b[^>]*>/g)].map((m) => m[0]);
  const shotImgs = imgTags.filter((tag) => /\ssrc(?:set)?="[^"]*screenshots\//.test(tag));
  check(shotImgs.length === 9, `${lang}: expected 9 screenshot images (3 hero + 6 cards), found ${shotImgs.length}`);
  for (const tag of shotImgs) {
    const src = /\ssrc="([^"]+)"/.exec(tag);
    check(/\ssrcset="[^"]*screenshots\/[^"]+-360\.webp\s+360w/.test(tag) && /\ssizes="[^"]+"/.test(tag),
      `${lang}: screenshot without WebP srcset/sizes: ${src ? src[1] : tag.slice(0, 60)}`);
  }
  check(!/screenshots\/[^"\s,]+\.png/i.test(src), `${lang}: page still references a PNG screenshot`);
  check(shotRefs.length === 6 && shotRefs.every((r) => /screenshots\/[a-z]+-1080\.webp$/.test(r)),
    `${lang}: expected 6 lightbox data-shot targets in 1080w WebP, found ${shotRefs.length}`);

  // --- external links ---
  const anchorTags = [...src.matchAll(/<a\b[^>]*>/g)].map((m) => m[0]);
  for (const tag of anchorTags) {
    const href = /\shref="([^"]+)"/.exec(tag);
    if (!href || !/^https?:/.test(href[1])) continue;
    check(href[1].startsWith("https://"), `${lang}: non-HTTPS external link: ${href[1]}`);
    if (/target="_blank"/.test(tag)) {
      const rel = /\srel="([^"]*)"/.exec(tag);
      check(!!rel && /\bnoopener\b/.test(rel[1]) && /\bnoreferrer\b/.test(rel[1]),
        `${lang}: external link without rel="noopener noreferrer": ${href[1]}`);
    }
  }
  check(external.length > 0, `${lang}: expected external links`);

  // --- static live region for the copy toast ---
  check(/<div class="toast" role="status" aria-live="polite"/.test(src),
    `${lang}: static toast live region is missing`);

  // --- no unsupported build claim (R8 is off in app/build.gradle.kts) ---
  check(!/minif/i.test(src), `${lang}: page claims a minified build, but isMinifyEnabled = false`);

  // --- JSON-LD ---
  const ldMatch = /<script type="application\/ld\+json">([\s\S]*?)<\/script>/.exec(src);
  if (check(!!ldMatch, `${lang}: JSON-LD block is missing`)) {
    try {
      const data = JSON.parse(ldMatch[1]);
      check(data["@type"] === "SoftwareApplication", `${lang}: JSON-LD @type should be SoftwareApplication`);
      check(data.license === "https://opensource.org/licenses/MIT", `${lang}: JSON-LD license should point to the MIT license`);
      const canonical = /<link rel="canonical" href="([^"]+)">/.exec(src);
      check(!!canonical && data.url === canonical[1], `${lang}: JSON-LD url does not match the canonical URL`);
      const ogImage = /<meta property="og:image" content="([^"]+)">/.exec(src);
      check(!!ogImage && data.screenshot === ogImage[1], `${lang}: JSON-LD screenshot should match og:image`);
    } catch (err) {
      check(false, `${lang}: JSON-LD is not valid JSON (${err.message})`);
    }
  }

  // --- social / overview image ---
  const og = /<meta property="og:image" content="([^"]+)">/.exec(src);
  const ogType = /<meta property="og:image:type" content="([^"]+)">/.exec(src);
  const twitterImage = /<meta name="twitter:image" content="([^"]+)">/.exec(src);
  if (check(!!og, `${lang}: og:image is missing`)) {
    const siteBase = "https://emellane.github.io/gestionnaire-fichiers/";
    check(og[1] === `${siteBase}screenshots/overview.jpg`, `${lang}: og:image should point to screenshots/overview.jpg`);
    check(!!ogType && ogType[1] === "image/jpeg", `${lang}: og:image:type should be image/jpeg`);
    check(!!twitterImage && twitterImage[1] === og[1], `${lang}: twitter:image should match og:image`);
    check(og[1].startsWith(siteBase) && fs.existsSync(path.join(docs, og[1].slice(siteBase.length))),
      `${lang}: og:image file is missing: ${og[1]}`);
  }
}

// --- screenshot assets: four WebP widths per screen, JPEG overview, no stale PNG ---
const shotDir = path.join(docs, "screenshots");
const shotSlugs = ["home", "browser", "storage", "analysis", "duplicates", "trash"];
for (const slug of shotSlugs) {
  for (const width of [360, 540, 720, 1080]) {
    check(fs.existsSync(path.join(shotDir, `${slug}-${width}.webp`)), `screenshots: missing ${slug}-${width}.webp`);
  }
}
check(fs.existsSync(path.join(shotDir, "overview.jpg")), "screenshots: missing overview.jpg");
const pngLeft = fs.readdirSync(shotDir).filter((f) => /\.png$/i.test(f));
check(pngLeft.length === 0, `screenshots: unexpected PNG files: ${pngLeft.join(", ")}`);

// --- repository license ---
check(fs.existsSync(path.join(root, "LICENSE")), "LICENSE file is missing at the repository root");

// --- English/French parity ---
const onlyEn = [...ids.en].filter((id) => !ids.fr.has(id));
const onlyFr = [...ids.fr].filter((id) => !ids.en.has(id));
check(onlyEn.length === 0 && onlyFr.length === 0,
  `EN/FR id parity: only EN [${onlyEn.join(", ")}], only FR [${onlyFr.join(", ")}]`);

// --- release facts repeated across both pages ---
const versions = new Set();
const hashes = new Set();
const sizes = new Set();
for (const [lang, page] of Object.entries(pages)) {
  const src = html[lang];
  for (const m of src.matchAll(/releases\/tag\/v([\d.]+)/g)) versions.add(`${m[1]} (${lang} release tag)`);
  for (const m of src.matchAll(/releases\/download\/v([\d.]+)\//g)) versions.add(`${m[1]} (${lang} download link)`);
  for (const m of src.matchAll(/gestionnaire-([\d.]+)\.apk/g)) versions.add(`${m[1]} (${lang} apk name)`);
  for (const m of src.matchAll(/<span class="brand-ver">([\d.]+)<\/span>/g)) versions.add(`${m[1]} (${lang} header badge)`);

  for (const m of src.matchAll(/<code class="sha">([0-9a-f]{64})<\/code>/g)) hashes.add(m[1]);
  for (const m of src.matchAll(/data-copy="([0-9a-f]{64})"/g)) hashes.add(m[1]);

  for (const m of src.matchAll(/(\d{1,3}(?:[ \u00a0,]\d{3})+)\s*(?:bytes|octets)/g)) {
    sizes.add(m[1].replace(/[^0-9]/g, ""));
  }
}
const versionList = [...new Set([...versions].map((v) => v.split(" ")[0]))];
check(versionList.length === 1, `release version mismatch: ${[...versions].join(", ")}`);
check(hashes.size === 1, `SHA-256 mismatch across the pages: ${[...hashes].join(", ")}`);
check(sizes.size === 1, `APK size mismatch across the pages: ${[...sizes].join(", ")}`);

const version = versionList[0] || "";
const sha = [...hashes][0] || "";
const size = [...sizes][0] ? Number([...sizes][0]) : NaN;

// --- optional APK verification ---
let apkPath = null;
const apkFlag = process.argv.indexOf("--apk");
if (apkFlag !== -1 && process.argv[apkFlag + 1]) {
  apkPath = path.resolve(process.argv[apkFlag + 1]);
  check(fs.existsSync(apkPath), `APK not found: ${apkPath}`);
} else if (version) {
  const candidates = [
    path.join(root, "dist", `gestionnaire-${version}.apk`),
    path.join(root, "dist", `GestionnaireFichiers-${version}.apk`),
  ];
  apkPath = candidates.find((candidate) => fs.existsSync(candidate)) || null;
}

if (apkPath && fs.existsSync(apkPath) && version) {
  const data = fs.readFileSync(apkPath);
  const actualSize = String(data.length);
  const actualSha = crypto.createHash("sha256").update(data).digest("hex");
  check(!Number.isNaN(size) && Number(actualSize) === size,
    `APK size mismatch: pages say ${size} bytes, ${path.basename(apkPath)} is ${actualSize} bytes`);
  check(sha === actualSha,
    `APK SHA-256 mismatch: pages say ${sha}, ${path.basename(apkPath)} is ${actualSha}`);
  notes.push(`APK verified: ${path.basename(apkPath)} (${actualSize} bytes, SHA-256 ${actualSha})`);
} else {
  notes.push("APK artifact not verified (no dist/gestionnaire-*.apk and no --apk argument)");
}

// --- report ---
for (const [lang] of Object.entries(pages)) {
  console.log(`${lang.toUpperCase()}: ${ids[lang].size} ids, ${anchors[lang].length} in-page anchors, release v${version}, ${size} bytes`);
}
for (const note of notes) console.log(`note: ${note}`);
if (errors.length) {
  console.error(`\n${errors.length} problem(s) found:`);
  for (const err of errors) console.error(`  - ${err}`);
  process.exit(1);
}
console.log(`\nSite check passed (${checks} checks).`);
