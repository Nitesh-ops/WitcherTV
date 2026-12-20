import SwiftUI

enum Theme {
    // Living-room high-contrast dark palette (matching Android colors.xml)
    static let bgPrimary = Color(hex: 0x0B0F19)
    static let bgSecondary = Color(hex: 0x121826)
    static let bgCard = Color(hex: 0x1A2235)
    static let bgCardFocused = Color(hex: 0x25324E)
    static let bgOverlay = Color(hex: 0x090D16).opacity(0.82)
    static let bgOsdPanel = Color(hex: 0x101624).opacity(0.90)
    static let bgPillInactive = Color(hex: 0x1E273B)
    static let bgPillSelected = Color(hex: 0x2A3A59)

    static let accentFocus = Color(hex: 0xFFB300)
    static let accentFocusSoft = Color(hex: 0xFFB300).opacity(0.20)
    static let accentSaffron = Color(hex: 0xFF7A00)
    static let accentLive = Color(hex: 0xEF4444)
    static let accentGreen = Color(hex: 0x22C55E)
    static let accentBlue = Color(hex: 0x38BDF8)
    static let accentStar = Color(hex: 0xFFD54F)

    static let textPrimary = Color.white
    static let textSecondary = Color(hex: 0xCBD5E1)
    static let textMuted = Color(hex: 0x94A3B8)
    static let textDark = Color(hex: 0x0B0F19)
    static let divider = Color(hex: 0x28344B)
}

extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}
