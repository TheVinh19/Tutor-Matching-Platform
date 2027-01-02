// The reader of pictures is served by Lumi itself: no page of an exam, and no request, goes to another site.
import { copyFileSync, mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const at = (name) => dirname(createRequire(import.meta.url).resolve(`${name}/package.json`));
const to = join(dirname(fileURLToPath(import.meta.url)), "..", "public", "ocr");
mkdirSync(to, { recursive: true });
copyFileSync(join(at("tesseract.js"), "dist", "worker.min.js"), join(to, "worker.min.js"));
// The browser takes the one of these that suits its processor.
for (const core of ["lstm", "simd-lstm", "relaxedsimd-lstm"]) copyFileSync(join(at("tesseract.js-core"), `tesseract-core-${core}.wasm.js`), join(to, `tesseract-core-${core}.wasm.js`));
copyFileSync(join(at("@tesseract.js-data/vie"), "4.0.0_best_int", "vie.traineddata.gz"), join(to, "vie.traineddata.gz"));
