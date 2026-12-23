// Serves the exported web build (dist/) on port 8081 for the browser tests, the way a real host
// must: files as they are, and index.html for every page address, such as /s/glow.
import { createReadStream, existsSync, statSync } from "node:fs";
import { createServer } from "node:http";
import { extname, join, normalize } from "node:path";
import { fileURLToPath } from "node:url";

const dist = fileURLToPath(new URL("../dist/", import.meta.url));
const types = {
  ".css": "text/css",
  ".html": "text/html; charset=utf-8",
  ".ico": "image/x-icon",
  ".js": "text/javascript",
  ".json": "application/json",
  ".png": "image/png",
  ".ttf": "font/ttf",
};

createServer((request, response) => {
  const path = decodeURIComponent(new URL(request.url, "http://localhost").pathname);
  const file = normalize(join(dist, path));
  const isFile = file.startsWith(normalize(dist)) && existsSync(file) && statSync(file).isFile();
  const served = isFile ? file : join(dist, "index.html");
  response.writeHead(200, { "Content-Type": types[extname(served)] ?? "application/octet-stream" });
  createReadStream(served).pipe(response);
}).listen(8081, "localhost", () => console.log("Serving dist/ on http://localhost:8081"));
