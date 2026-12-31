// Remote feature packs are declarative workflows, never downloaded executable code.
// Each step uses an existing Android operation, so the app's normal permission checks still apply.
export const FEATURE_VERSION = 1;

export const FEATURES = [
  {
    id: "open_android_settings",
    name: "Open Android Settings",
    description: "Open the phone's system Settings app.",
    steps: [
      { operation: "launch_app", capability: "apps", args: { package: "com.android.settings" } },
    ],
  },
] as const;
