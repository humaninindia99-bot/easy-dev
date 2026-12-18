import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.easydev.app',
  appName: 'EASY DEV',
  webDir: 'dist',
  server: {
    androidScheme: 'https',
    // The backend URL is user-configurable in Settings and may be a plain
    // http:// LAN address; AndroidManifest also sets usesCleartextTraffic.
    cleartext: true,
  },
};

export default config;
