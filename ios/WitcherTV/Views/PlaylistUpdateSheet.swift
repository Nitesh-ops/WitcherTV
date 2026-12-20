import SwiftUI

struct PlaylistUpdateSheet: View {
    @EnvironmentObject private var prefs: PrefsManager
    @EnvironmentObject private var repository: ChannelRepository
    @Environment(\.dismiss) private var dismiss

    let onShowToast: (String) -> Void

    @State private var isChecking = true
    @State private var channelReport = ""
    @State private var checkFailed = false

    private var lang: String { prefs.appLanguage }
    private var appVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.2"
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(isChecking ? L10n.string("update_checking", lang: lang) : L10n.string("update_done_finished", lang: lang))
                        .font(.subheadline)
                        .foregroundColor(Theme.textSecondary)

                    // Channels card
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text(L10n.string("update_channels_heading", lang: lang))
                                .font(.caption.weight(.bold))
                                .foregroundColor(Theme.accentFocus)
                            Spacer()
                            if isChecking {
                                ProgressView()
                                    .tint(Theme.accentFocus)
                            } else {
                                Image(systemName: checkFailed ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
                                    .foregroundColor(checkFailed ? Theme.accentFocus : Theme.accentGreen)
                            }
                        }

                        Text(channelReport.isEmpty ? L10n.string("update_fetching_channels", lang: lang) : channelReport)
                            .font(.subheadline)
                            .foregroundColor(Theme.textPrimary)
                    }
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Theme.bgCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 14, style: .continuous)
                            .stroke(Theme.divider, lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                    // App version card
                    VStack(alignment: .leading, spacing: 12) {
                        Text(L10n.string("update_app_heading", lang: lang))
                            .font(.caption.weight(.bold))
                            .foregroundColor(Theme.accentBlue)

                        Text(L10n.format("update_app_ios_info", lang: lang, appVersion))
                            .font(.subheadline)
                            .foregroundColor(Theme.textPrimary)

                        Link(destination: PrefsManager.releasesURL) {
                            HStack {
                                Image(systemName: "arrow.up.right.square.fill")
                                Text(L10n.string("btn_open_releases", lang: lang))
                                    .fontWeight(.bold)
                            }
                            .foregroundColor(Theme.textDark)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(Theme.accentFocus)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                    }
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Theme.bgCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 14, style: .continuous)
                            .stroke(Theme.divider, lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                    HStack(spacing: 12) {
                        Button {
                            URLCache.shared.removeAllCachedResponses()
                            onShowToast(L10n.string("toast_logos_cleared", lang: lang))
                        } label: {
                            Text(L10n.string("btn_clear_logos", lang: lang))
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(Theme.textPrimary)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Theme.bgPillInactive)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }

                        Button {
                            Task { await runCheck() }
                        } label: {
                            Text(L10n.string("btn_check_again", lang: lang))
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(Theme.textPrimary)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Theme.bgPillSelected)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                        .disabled(isChecking)
                    }
                }
                .padding(16)
            }
            .background(Theme.bgPrimary)
            .navigationTitle(L10n.string("update_title", lang: lang))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("btn_done", lang: lang)) {
                        dismiss()
                    }
                    .fontWeight(.bold)
                    .foregroundColor(Theme.accentFocus)
                }
            }
        }
        .preferredColorScheme(.dark)
        .task {
            await runCheck()
        }
    }

    private func runCheck() async {
        isChecking = true
        checkFailed = false
        channelReport = L10n.string("update_fetching_channels", lang: lang)

        do {
            let diff = try await repository.refresh(from: prefs.playlistURL, prefs: prefs)
            var report = L10n.format("update_channels_total", lang: lang, diff.totalCount)
            if diff.addedCount > 0 {
                report += L10n.format("update_channels_added", lang: lang, diff.addedCount)
            }
            if diff.updatedCount > 0 {
                report += L10n.format("update_channels_refreshed", lang: lang, diff.updatedCount)
            }
            if diff.addedCount == 0 && diff.updatedCount == 0 {
                report += L10n.string("update_channels_latest", lang: lang)
            }
            if diff.removedCount > 0 {
                report += L10n.format("update_channels_removed", lang: lang, diff.removedCount)
            }
            channelReport = report
        } catch {
            checkFailed = true
            channelReport = L10n.format("update_channels_error", lang: lang, error.localizedDescription, repository.channels.count)
        }
        isChecking = false
    }
}
