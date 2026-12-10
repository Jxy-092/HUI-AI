import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";

const target = process.env.API_TARGET || "http://127.0.0.1:8090";
const port = Number(process.env.FRONTEND_PORT || 8081);
const proxy = {
    "/api": { target, changeOrigin: true }
};

export default defineConfig({
    plugins: [vue()],
    server: { host: "127.0.0.1", port, strictPort: true, proxy },
    preview: { host: "127.0.0.1", port, strictPort: true, proxy }
});
