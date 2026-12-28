# Sticky Reminders (`dev.husoelrey.stickyreminders`)

Lightweight standalone Android app (zero root required at runtime) that keeps **TickTick** and **Alarm Clock Xtreme** reminder notifications pinned across swipes, "Clear All", target app stops, and full device reboots until you explicitly tap **Complete**, **Snooze**, or **Done**.

## How it works

1. `StickyListenerService` (`NotificationListenerService`) watches TickTick reminder channels (`task_reminder_notification_channel`, `habit_reminder_notification_channel`, `countdown_reminder_notification_channel`) and Alarm Clock Xtreme's reminder channel (`com.alarmclock.xtreme.REMINDERS_CHANNEL`).
2. Active reminders are persisted atomically to Device Protected Storage (`sticky_reminders.json`) while live `PendingIntent`s (`Complete`, `Snooze`, `Done`, tap-to-open) are cached in memory.
3. With **Auto-takeover (4s delay)** enabled (default), Sticky Reminders lets the source app finish its own sound, vibration, and heads-up alert, then silently posts the persistent guard notification and cancels the source notification. You can toggle this off in the dashboard to fall back to reactive takeover (only after swipe/Clear All/app stop).
4. If the original app explicitly cancels a reminder (`REASON_APP_CANCEL` — e.g. tapped Complete/Snooze/Done or completed in-app before takeover), it is removed from the store and any pending takeover is canceled.
5. On any other removal (swipe, "Clear All", target app stop/crash, timeout) or after a reboot (`LOCKED_BOOT_COMPLETED` / `BOOT_COMPLETED`), `GuardNotifier` immediately posts a persistent guard notification (`ONGOING_EVENT | NO_CLEAR`) with a compact `SR` header + app name + timestamp, in a **separate per-app channel and notification group** (`GROUP_TICKTICK` / `GROUP_ALARMCLOCK`) using **that app's own monochrome icon** (dynamically captured from the source notification via `IconCache`, with crisp built-in vector fallbacks) and matching action buttons.
6. Each guard notification and group summary attaches a `publicVersion` (`VISIBILITY_PUBLIC`) so reminder details remain readable on the lock screen even when global "Hide sensitive notification content" is enabled for banking and messaging apps.
7. Swiping the guard notification triggers an instant re-post via both `onNotificationRemoved` and `RePostReceiver` (`deleteIntent`).
8. TickTick's **Complete**, **Snooze**, and tap-to-open also work after a reboot via TickTick's exported `AlertActionDispatchActivity` fallback.

## Build

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleRelease
```
