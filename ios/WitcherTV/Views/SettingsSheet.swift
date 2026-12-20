import SwiftUI

struct SettingsSheet: View {
    @EnvironmentObject private var prefs: PrefsManager
    @EnvironmentObject private var repository: ChannelRepository
    @Environment(\.dismiss) private var dismiss

    let onShowToast: (String) -> Void

    @State private var urlDraft = ""
    @State private var selectedQuality: QualityMode = .auto
    @State private var autoPlayDraft = false

    private var lang: String { prefs.appLanguage }

    var body: some View {
        NavigationStack {
            Form {
                Section(header: Text(L10n.string("settings_language", lang: lang))) {
                    Picker(L10n.string("settings_language", lang: lang), selection: $prefs.appLanguage) {
                        Text(L10n.string("lang_english", lang: lang)).tag(L10n.langEnglish)
                        Text(L10n.string("lang_hindi", lang: lang)).tag(L10n.langHindi)
                    }
                    .pickerStyle(.segmented)
                }

                Section(header: Text(L10n.string("settings_default_quality", lang: lang))) {
                    ForEach(QualityMode.allCases) { mode in
                        Button {
                            selectedQuality = mode
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(mode.localizedLabel(lang))
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundColor(Theme.textPrimary)
                                    Text(mode.localizedDesc(lang))
                                        .font(.caption)
                                        .foregroundColor(Theme.textMuted)
                                }
                                Spacer()
                                if selectedQuality == mode {
                                    Image(systemName: "checkmark.circle.fill")
                                        .foregroundColor(Theme.accentFocus)
                                }
                            }
                        }
                    }
                }

                Section {
                    Toggle(L10n.string("settings_auto_play", lang: lang), isOn: $autoPlayDraft)
                        .tint(Theme.accentFocus)
                }

                Section(header: Text(L10n.string("settings_playlist_url", lang: lang))) {
                    TextField(PrefsManager.defaultPlaylistURL, text: $urlDraft, axis: .vertical)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .lineLimit(2...4)
                }

                Section(header: Text(L10n.string("settings_actions", lang: lang))) {
                    Button(L10n.string("btn_reset_url", lang: lang)) {
                        urlDraft = PrefsManager.defaultPlaylistURL
                        onShowToast(L10n.string("toast_default_url_restored", lang: lang))
                    }
                    .foregroundColor(Theme.accentBlue)

                    Button(L10n.string("btn_clear_favs", lang: lang), role: .destructive) {
                        prefs.clearFavorites()
                        onShowToast(L10n.string("toast_favs_cleared", lang: lang))
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(Theme.bgPrimary)
            .navigationTitle(L10n.string("settings_title", lang: lang))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(L10n.string("btn_close", lang: lang)) {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("btn_save_refresh", lang: lang)) {
                        saveAndRefresh()
                    }
                    .fontWeight(.bold)
                    .foregroundColor(Theme.accentFocus)
                }
            }
        }
        .preferredColorScheme(.dark)
        .onAppear {
            urlDraft = prefs.playlistURL
            selectedQuality = prefs.qualityMode
            autoPlayDraft = prefs.autoPlayLastChannel
        }
    }

    private func saveAndRefresh() {
        let trimmed = urlDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.hasPrefix("http://") || trimmed.hasPrefix("https://") else {
            onShowToast(L10n.string("toast_invalid_url", lang: lang))
            return
        }

        prefs.playlistURL = trimmed
        prefs.qualityMode = selectedQuality
        prefs.autoPlayLastChannel = autoPlayDraft
        onShowToast(L10n.string("toast_settings_saved", lang: lang))

        Task {
            do {
                let diff = try await repository.refresh(from: trimmed, prefs: prefs)
                onShowToast(L10n.format("toast_updated_channels", lang: lang, diff.totalCount))
            } catch {
                onShowToast(L10n.format("toast_refresh_failed", lang: lang, error.localizedDescription))
            }
        }
        dismiss()
    }
}
