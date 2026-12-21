// Copies the single-file mobile UI (src/index.html) into www/ for Capacitor.
import { copyFileSync, mkdirSync } from "node:fs";
import { join } from "node:path";

const root = join(import.meta.dir, "..");
mkdirSync(join(root, "www"), { recursive: true });
copyFileSync(join(root, "src/index.html"), join(root, "www/index.html"));
console.log("mobile www built");
