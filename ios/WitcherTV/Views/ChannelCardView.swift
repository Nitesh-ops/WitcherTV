import SwiftUI

struct ChannelCardView: View {
    let channel: Channel
    let isFavorite: Bool
    let lang: String
    let onTap: () -> Void
    let onToggleFavorite: () -> Void

    var body: some View {
        Button(action: onTap) {
            VStack(alignment: .leading, spacing: 8) {
                ZStack(alignment: .topTrailing) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .fill(Color.white.opacity(0.06))
                            .frame(height: 82)

                        if let url = URL(string: channel.logoUrl), !channel.logoUrl.isEmpty {
                            AsyncImage(url: url) { phase in
                                switch phase {
                                case .success(let image):
                                    image
                                        .resizable()
                                        .scaledToFit()
                                        .padding(10)
                                        .frame(maxWidth: .infinity, maxHeight: 82)
                                default:
                                    initialsView
                                }
                            }
                        } else {
                            initialsView
                        }
                    }

                    Button(action: onToggleFavorite) {
                        Image(systemName: isFavorite ? "star.fill" : "star")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(isFavorite ? Theme.accentStar : Theme.textMuted)
                            .padding(6)
                            .background(Theme.bgOverlay.opacity(0.75))
                            .clipShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .padding(6)
                }

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        Text(L10n.format("ch_badge", lang: lang, channel.number))
                            .font(.system(size: 10, weight: .bold))
                            .foregroundColor(Theme.accentFocus)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Theme.accentFocusSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 4, style: .continuous))

                        if !channel.resolutionHint.isEmpty {
                            Text(channel.resolutionHint.uppercased())
                                .font(.system(size: 9, weight: .bold))
                                .foregroundColor(Theme.accentBlue)
                                .padding(.horizontal, 5)
                                .padding(.vertical, 2)
                                .background(Theme.accentBlue.opacity(0.16))
                                .clipShape(RoundedRectangle(cornerRadius: 4, style: .continuous))
                        }

                        Spacer(minLength: 0)
                    }

                    Text(channel.name)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(Theme.textPrimary)
                        .lineLimit(1)

                    Text(channel.category.localizedName(lang))
                        .font(.system(size: 11, weight: .medium))
                        .foregroundColor(Theme.textMuted)
                        .lineLimit(1)
                }
            }
            .padding(10)
            .background(Theme.bgCard)
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(Theme.divider, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button(action: onTap) {
                Label(channel.name, systemImage: "play.fill")
            }
            Button(action: onToggleFavorite) {
                Label(
                    L10n.string(isFavorite ? "btn_favorited" : "btn_favorite", lang: lang),
                    systemImage: isFavorite ? "star.slash" : "star.fill"
                )
            }
        }
    }

    private var initialsView: some View {
        Text(channel.initials)
            .font(.system(size: 24, weight: .bold, design: .rounded))
            .foregroundColor(Theme.accentFocus.opacity(0.9))
    }
}
