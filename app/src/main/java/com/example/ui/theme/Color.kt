package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Orion — Futuristic Precision Neumorphism Palette
// Dark Mode: Obsidian Titanium Matte Slate + Surgical Ice Cyan LED accent
// Light Mode: Ceramic Frost Aluminum + Crisp Cobalt Cyan LED accent
// Authentic Neumorphism rule: sculpted surfaces share the exact base hue as the canvas,
// shaped via opposing soft specular highlight (top-left) and deep ambient cast shadow (bottom-right).

// ─── Dark Mode: Obsidian Titanium Neo ────────────────────────────────────────
val OrionNeoDarkCanvas = Color(0xFF161922)
val OrionNeoDarkSurface = Color(0xFF161922)
val OrionNeoDarkRaisedTop = Color(0xFF1D222E)
val OrionNeoDarkRaisedBottom = Color(0xFF13161E)
val OrionNeoDarkLightShadow = Color(0xFF2D3548)   // Top-left cool titanium lift
val OrionNeoDarkDarkShadow = Color(0xFF090B10)    // Bottom-right deep ambient shadow
val OrionNeoDarkInsetBg = Color(0xFF11141C)       // Carved concave interior
val OrionNeoDarkInsetTop = Color(0xFF0D1016)
val OrionNeoDarkInsetBottom = Color(0xFF1B202C)

// ─── Light Mode: Ceramic Frost Neo ───────────────────────────────────────────
val OrionNeoLightCanvas = Color(0xFFE6ECF5)
val OrionNeoLightSurface = Color(0xFFE6ECF5)
val OrionNeoLightRaisedTop = Color(0xFFF0F5FC)
val OrionNeoLightRaisedBottom = Color(0xFFDCE4F0)
val OrionNeoLightLightShadow = Color(0xFFFFFFFF)  // Crisp porcelain top-left lift
val OrionNeoLightDarkShadow = Color(0xFFB8C4D6)   // Cool steel-blue bottom-right shadow
val OrionNeoLightInsetBg = Color(0xFFD8E0EC)      // Carved concave interior
val OrionNeoLightInsetTop = Color(0xFFCFD8E6)
val OrionNeoLightInsetBottom = Color(0xFFEFF3FA)

// ─── Futuristic Precision Accent Tokens ──────────────────────────────────────
val OrionNeoDarkAccent = Color(0xFF38BDF8)        // Electric Ice Cyan
val OrionNeoDarkAccentDeep = Color(0xFF0EA5E9)
val OrionNeoLightAccent = Color(0xFF0284C7)       // Crisp Cobalt Cyan
val OrionNeoLightAccentDeep = Color(0xFF0369A1)

// ─── Legacy Token Exports (mapped cleanly to Futuristic Neumorphic palette) ──
val OrionBackground = OrionNeoDarkCanvas
val OrionSecondaryBackground = OrionNeoDarkSurface
val OrionElevatedSurface = OrionNeoDarkRaisedTop

val OrionGlassFillTop = OrionNeoDarkRaisedTop
val OrionGlassFillMid = OrionNeoDarkSurface
val OrionGlassFillBottom = OrionNeoDarkRaisedBottom
val OrionGlassBorderBright = Color(0x2BFFFFFF)
val OrionGlassBorderMid = Color(0x16FFFFFF)
val OrionGlassBorderBottom = Color(0x30000000)
val OrionGlassInnerShadow = Color(0x4D000000)
val OrionGlassSurface = OrionNeoDarkSurface
val OrionGlassHighlight = OrionNeoDarkLightShadow
val OrionGlassBorder = Color(0x22FFFFFF)
val OrionGlassBorderActive = Color(0x6638BDF8)

val OrionLightBackground = OrionNeoLightCanvas
val OrionLightSecondaryBackground = OrionNeoLightSurface
val OrionLightElevatedSurface = OrionNeoLightRaisedTop
val OrionLightGlassFillTop = OrionNeoLightRaisedTop
val OrionLightGlassFillMid = OrionNeoLightSurface
val OrionLightGlassFillBottom = OrionNeoLightRaisedBottom
val OrionLightGlassBorderBright = OrionNeoLightLightShadow
val OrionLightGlassBorderMid = Color(0x1A182235)
val OrionLightGlassBorderBottom = Color(0x22182235)
val OrionLightBorder = Color(0x1C182235)
val OrionLightTextPrimary = Color(0xFF141B29)
val OrionLightTextSecondary = Color(0xFF546178)

// Restrained Accent Exports
val OrionPrimaryCyan = OrionNeoDarkAccent
val OrionPrimaryCyanDim = Color(0xFF7DD3FC)
val OrionAquaGlow = Color(0xFFE0F2FE)
val OrionSecondaryViolet = Color(0xFF818CF8)
val OrionSecondaryVioletDim = Color(0xFF4F46E5)
val OrionElectricBlue = Color(0xFF38BDF8)
val OrionDeepCobalt = Color(0xFF0369A1)
val OrionLightPrimaryBlue = OrionNeoLightAccent
val OrionAmbientGlowBlue = Color(0xFF1B283C)
val OrionCosmicGlowPurple = Color(0xFF1E2235)

// High-Contrast Architectural Ink (Dark Mode)
val OrionTextPrimary = Color(0xFFF1F5F9)
val OrionTextSecondary = Color(0xFF94A3B8)
val OrionTextMuted = Color(0xFF64748B)

// Surgical Semantic Status Colors (used strictly for real status meaning)
val OrionStatusVerified = Color(0xFF34D399)       // Precision Emerald — Live / Granted / Verified
val OrionStatusVerifiedLight = Color(0xFF059669)
val OrionStatusWarning = Color(0xFFFBBF24)        // Luminous Amber — Paused / Approval
val OrionStatusWarningLight = Color(0xFFD97706)
val OrionStatusError = Color(0xFFFB7185)          // Laser Rose — Emergency Stop / Error
val OrionStatusErrorLight = Color(0xFFE11D48)
val OrionStatusActive = OrionStatusVerified

// Subtle Brand Icon Tints (for official AI assistant marks only)
val OrionBrandChatGpt = Color(0xFF10A37F)
val OrionBrandClaude = Color(0xFFD97757)
val OrionBrandGemini = Color(0xFF4285F4)
