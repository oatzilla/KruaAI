# 🍳 KruaAI (ครัวเอไอ) — AI Cooking & Smart Thai Market App

Native Android app (**Kotlin + Jetpack Compose + SQLite**) built with a warm **Expressive Samsung One UI Bento** design, offline-first delicious Thai & International recipes, **Gemini 2.5 Flash AI Chef**, **Smart Non-Linear Scaling**, **Thai Market Checklist with Budget Tracking**, **Cook Journal with Refinement Notes**, **Hands-Free Cooking Mode (TTS + Timers)**, and **Token-Free Direct GitHub OTA Updates**.

## ✨ Key Features
- **42 Curated Popular Recipes Offline** (~75% Thai classics + ~25% Japanese, Korean & Western) with mouthwatering studio dish photos and chef tips.
- **Smart Chef Scaling Engine:**
  - Scale by **People × Meals** with **Non-Linear Seasoning Dampening** (~18% gentler on salt/fish sauce/chilies for large batches).
  - **Reverse Ingredient Anchor:** tap any ingredient (e.g., *"I have 180g minced pork"*) to recalculate the entire recipe automatically.
  - Real-time Thai market THB cost breakdown (`Total`, `To Buy`, `Per Serving`) automatically deducting Pantry staples at home.
- **Gemini 2.5 Flash AI Chef (Free via Google AI Studio):**
  - Type any dish not in the app + people/meals/budget/dietary preferences → structured JSON recipe ready to save, scale, and add to your shopping list.
  - **Fridge Photo Vision:** snap/pick a photo of your fridge ingredients → get 3 cookable dish ideas.
  - **AI Recipe Adaptation:** adapt any recipe in 1 tap (e.g., low-oil clean version, kid-friendly non-spicy).
- **Cook Journal & Refinement Notes:**
  - Log every real cook with star rating, actual cost, real dish photo, taste notes, and **"โน้ตปรับแก้รอบหน้า"** that surfaces automatically at the top of the recipe & in Cooking Mode next time!
- **Smart Thai Market Checklist & Pantry Prices:**
  - Aggregates ingredients across multiple dishes, grouped by Thai market zone (`เนื้อสัตว์`, `ผักสด`, `ไข่/นม`, `เครื่องปรุง`, `ของแห้ง`), tracks actual paid prices, and shares cleanly to LINE in 1 tap.
- **Hands-Free Cooking Mode:** `FLAG_KEEP_SCREEN_ON`, large Thai text, inline countdown timers with vibration alert, and Thai Android `TextToSpeech`.
- **Direct In-App GitHub OTA Updates:** zero-token updates directly from GitHub Releases (`oatzilla/KruaAI`).

## 🚀 Build & Release
```bash
./scripts/release.sh 1.0.1 "Release notes"
```

## 🔒 Privacy & Security
- Zero hardcoded API keys or tokens in source or APK.
- Your free Google AI Studio Gemini API key is stored locally on-device only.
- Recipes, Cook Journal photos, shopping lists, and prices are stored offline-first in SQLite.
