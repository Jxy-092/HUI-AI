import { createApp } from "vue";
import App from "./App.vue";
import "./styles.css";

// iOS resizes the visual viewport when the keyboard opens.
const viewport = window.visualViewport;
function updateViewport() {
    if (viewport.scale === 1) {
        document.documentElement.style.setProperty("--visible-height", viewport.height + "px");
    }
}
if (viewport) {
    updateViewport();
    viewport.addEventListener("resize", updateViewport);
}

createApp(App).mount("#app");
