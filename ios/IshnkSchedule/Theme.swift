import SwiftUI

extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255.0,
            green: Double((hex >> 8) & 0xFF) / 255.0,
            blue: Double(hex & 0xFF) / 255.0,
            opacity: alpha
        )
    }
}

/// Палитра приложения 1:1 с Android (values/colors.xml и values-night/colors.xml).
struct Theme {
    let isDark: Bool
    let bg: Color
    let card: Color
    let accent: Color
    let accentBorder: Color
    let ownSubgroupBg: Color
    let textPrimary: Color
    let textDim: Color

    static func make(dark: Bool) -> Theme {
        if dark {
            return Theme(
                isDark: true,
                bg: Color(hex: 0x16171A),
                card: Color(hex: 0x22242A),
                accent: Color(hex: 0x9FB2D8),
                accentBorder: Color(hex: 0x9FB2D8, alpha: 0xB3 / 255.0),
                ownSubgroupBg: Color(hex: 0x9FB2D8, alpha: 0x3D / 255.0),
                textPrimary: Color(hex: 0xE9E6DF),
                textDim: Color(hex: 0x8B9099)
            )
        }
        return Theme(
            isDark: false,
            bg: Color(hex: 0xF5F5F5),
            card: Color(hex: 0xFFFFFF),
            accent: Color(hex: 0x4A6DA8),
            accentBorder: Color(hex: 0x4A6DA8, alpha: 0x99 / 255.0),
            ownSubgroupBg: Color(hex: 0x4A6DA8, alpha: 0x3D / 255.0),
            textPrimary: Color(hex: 0x1F2226),
            textDim: Color(hex: 0x6B7078)
        )
    }
}
