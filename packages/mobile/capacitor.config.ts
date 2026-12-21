import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "com.easydev.app",
  appName: "Easy Dev",
  webDir: "www",
  android: {
    // The easydev server is usually reached over plain HTTP on a LAN/VPS.
    allowMixedContent: true,
  },
  server: {
    androidScheme: "https",
    cleartext: true,
  },
};

export default config;
