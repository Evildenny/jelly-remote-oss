# Design rules: Jelly Remote and Remote for Emby

Read this before changing any screen, on Android or iOS. It is short on purpose: if a screen needs
something this file doesn't cover, use the platform's own component and add a line here.

The app should look like it ships with the phone: Material 3 on Android, Apple's Human Interface
Guidelines on iOS. The two apps share colors and words, not layouts or widgets.

## Color

Neutral surfaces, one accent. The accent is the coral from the icon. It marks what you can press
and what is selected or playing, and nothing else.

| Token | Dark | Light | Use |
|---|---|---|---|
| accent | `#FF8FA3` | `#B23A55` | Primary buttons, selected row, progress, sliders, links |
| on-accent | `#4A0B1C` | `#FFFFFF` | Text and icons on the accent |
| accent-container | `#5C2333` | `#FFD9DF` | Selected row background, tonal buttons |
| background | `#121212` | `#FAFAFA` | Screen background (Android) |
| surface-1 | `#1C1C1E` | `#FFFFFF` | Rows, sheets |
| surface-2 | `#242426` | `#F2F2F4` | Grouped-list inset, D-pad, text fields |
| surface-3 | `#2E2E31` | `#E8E8EB` | Pressed state, guide cells |
| text | `#ECECEE` | `#1B1B1D` | Body and titles |
| text-secondary | `#B4B4BA` | `#55555C` | Subtitles, metadata. At least 4.5:1 on surface-1 |
| divider | `#38383C` | `#DCDCE0` | Hairline dividers (1 px / 0.5 pt) |
| record | `#E5484D` | `#C62828` | Recording only (semantic, not a second accent) |
| error | M3 / `.red` | M3 / `.red` | Errors and destructive actions (Sign out, Cancel recording) |

- iOS uses the system's semantic colors (`.systemBackground`, `.secondarySystemGroupedBackground`,
  `.label`, `.secondaryLabel`, `.separator`) and sets only the accent (`.tint`). It follows the
  phone's light or dark setting: no `.preferredColorScheme(.dark)`.
- Android maps the table onto a Material 3 `ColorScheme` (tonal surfaces `surfaceContainer*`);
  only `primary*` is coral. `secondary` and `tertiary` are neutral grays.
- No purple, indigo, lavender, mint or teal anywhere. No gradients except the dimmed artwork
  backdrop behind Now playing.
- Never fade text with `alpha`/`opacity`: use text-secondary.

## Type

System fonts only: Roboto via the default Material 3 type scale on Android, SF Pro with Dynamic
Type text styles on iOS (`.body`, `.headline`, `.subheadline`…). No custom families, no
`.system(size:)` for text, no letter-spacing changes.

| Role | Android | iOS |
|---|---|---|
| Screen title | TopAppBar `titleLarge` (large bar on top-level screens) | Large navigation title |
| Section header | `titleSmall`, sentence case, text color | Grouped list section header (system) |
| Row title | `bodyLarge` / `titleMedium` | `.body` / `.headline` |
| Row detail | `bodyMedium`, text-secondary | `.subheadline`, `.secondary` |
| Fine print | `bodySmall`, text-secondary | `.footnote`, `.secondary` |

Smallest text anywhere is 12 sp / `.caption`. All-caps only for the TV's six-character pairing code.

## Spacing, size, shape

- Spacing steps: 4, 8, 12, 16, 24, 32. Screen edge padding 16.
- Touch targets: at least 48 dp (Android) / 44 pt (iOS), including icon buttons and D-pad keys.
- Corner radius: 12 for artwork and sheets, 8 for small artwork and guide cells, full pill only for
  buttons that are pills on the platform. No other values.
- Main actions sit in the bottom half: transport controls, Play, Connect.

## Components

- Lists: full-width rows with hairline dividers (Android `ListItem` + `HorizontalDivider`), or
  inset grouped lists (iOS `List` with `.insetGrouped`). Not a card per row.
- One container level at most. A row never sits in a card inside another card or panel.
- Buttons: one filled button per screen for the main action; the rest are tonal (Android) /
  `.bordered` (iOS) or text buttons. Same icon rule for all buttons in a row: all have icons or none.
- Pickers and choices (audio track, subtitles, sleep timer, Move to): `ModalBottomSheet` with
  drag handle on Android, `.sheet` with `.presentationDetents([.medium, .large])` on iOS.
- Confirmations: platform `AlertDialog` / `.confirmationDialog`. Destructive buttons use the error
  color (`role: .destructive` on iOS).
- Navigation: standard TopAppBar on Android; native `NavigationStack` and `TabView` on iOS.
  No custom navigation bar appearance.
- Icons: Material Symbols (outlined, 24 dp) on Android; SF Symbols on iOS. Never emoji.
- Status ("Playing", "Paused", "Recording"): an icon plus a word. A colored dot alone is not a status.
- Badges: "Pro" is a lock icon on locked items, not a colored capsule.

## Motion and touch feedback

- Animate only real state changes: loading, a row appearing or leaving, play/pause swapping. Use
  the platform's default durations. No pulsing, bouncing or fade-in-on-scroll.
- Haptics: Android `HapticFeedbackType` / `View.performHapticFeedback`; iOS `.sensoryFeedback`.
  - Light tap (`KEYBOARD_TAP` / `.impact(.light)`): D-pad, volume, OK, Back, Home.
  - Selection (`SEGMENT_TICK` / `.selection`): choosing a device, track, timer.
  - Confirm (`CONFIRM` / `.success`): pairing done, recording scheduled, purchase done.
  - Reject (`REJECT` / `.error`): a command the TV refused.

## Empty, loading and error states

- Loading: a progress indicator in place of the content (linear under the app bar for refreshes).
- Empty: a title saying what's missing and one line saying what to do, plus the action as a button
  when there is one. No illustrations, no emoji, no exclamation marks.
- Errors: say what failed and what to try, in the place it happened.

## Words

- Say what happens: "Play on Living Room TV", not "Start your viewing experience".
- Sentence case everywhere. No marketing adjectives (seamless, powerful, effortless, ultimate).
- No exclamation marks except "Thank you".
- Never explain how the app works inside ("uses the WebSocket…") unless it helps fix a problem.

## Banned

Purple/indigo palettes, gradients, glassmorphism, emoji in UI, nested cards, pulsing dots,
"LIVE"/"NEW" tags on things that aren't live or new, tiny all-caps labels above headings, gray text
faded with alpha, custom fonts, hard-coded status-bar or home-indicator padding, centered custom
modals in place of platform sheets and dialogs, icon buttons smaller than the touch target.
