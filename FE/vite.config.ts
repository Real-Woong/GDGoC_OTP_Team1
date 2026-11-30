import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwind from "@tailwindcss/vite";
// base "./": GitHub Pages(/GDGoC_OTP_Team1/ 아래)와 로컬 모두에서 파일 경로가 맞도록 상대 경로로 빌드한다.
// 화면 이동은 HashRouter(/#/payslips)라서 Pages에서 새로고침해도 404가 나지 않는다.
export default defineConfig({ base: "./", plugins: [react(), tailwind()] });
