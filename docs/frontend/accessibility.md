# DocGen Web GUI — Accessibility & Responsiveness Reference

The DocGen frontend targets **WCAG 2.2 Level AA** practices for keyboard operability, contrast, semantic landmarks, and responsive layout across desktop, tablet, and mobile viewports.

## Keyboard & Focus Guarantees

- **Skip to Main Content:** First focusable element on every page (`#main-content`, `tabIndex={-1}`).
- **Global Shortcuts:**
  - `Ctrl+K` / `Cmd+K`: Open/close Command Palette (`role="combobox"`, `ArrowUp`/`ArrowDown`/`Enter`/`Escape`, focus restoration).
  - `Ctrl+B` / `Cmd+B`: Collapse/expand desktop sidebar (ignored while focus is inside editable inputs, textareas, selects, or `contentEditable` elements).
  - `Escape`: Dismisses all dialogs (First-Run Wizard, Command Palette, Notification Center, Confirm Dialogs, Mobile Navigation Drawer).
- **Visible Focus Rings:** Consistent `focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]` across buttons, tabs, switches, links, and disclosure controls.
- **Safety Invariant:** No keyboard shortcut ever approves plans/operations, toggles repository write permissions, or deletes resources.

## Semantic Structure & Screen Readers

- Explicit landmarks (`<aside>`, `<header>`, `<nav aria-label="...">`, `<main id="main-content">`, `<footer>`).
- Status updates and errors use `role="status"` and `role="alert"` appropriately; collapsible technical error details expose `aria-expanded`.
- Custom interactive controls (`Tabs`, `Switch`, `DiffViewer` toggles, `ModuleDependencyGraph`) expose proper ARIA roles (`tablist`/`tab`/`aria-selected`, `switch`/`aria-checked`, `aria-pressed`, `role="img"` + `<select>` keyboard fallback).
- Document `<html lang>` stays synchronized with active locale (`pt-BR` or `en-US`).

## Contrast & Responsive Verification

- Dark and Light themes define explicit foreground/background/border tokens in `gui/src/styles/tokens.css` calibrated for AA contrast on surfaces, badges, diffs, and form controls.
- Verified with zero horizontal document overflow (`scrollWidth <= clientWidth`) in Playwright across `360×800`, `390×844`, `768×1024`, `1280×800`, and `1440×900` viewports.
