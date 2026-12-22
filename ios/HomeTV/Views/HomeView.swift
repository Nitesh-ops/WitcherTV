import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var prefs: PrefsManager
    @EnvironmentObject private var repository: ChannelRepository
    @Environment(\.horizontalSizeClass) private var sizeClass

    let onPlayChannel: (_ playlist: [Channel], _ index: Int, _ listTitle: String) -> Void

    @State private var selectedCategory: ChannelCategory = .all
    @State private var searchText = ""
    @State private var showSearch = false
    @State private var showVoiceSheet = false
    @State private var showSettings = false
    @State private var showUpdates = false
    @State private var showQualityPicker = false
    @State private var toastText: String?

    private var lang: String { prefs.appLanguage }

    private var filteredChannels: [Channel] {
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !q.isEmpty {
            return repository.channels.filter {
                $0.name.lowercased().contains(q) ||
                    "\($0.number)" == q ||
                    $0.category.matchesSearch(q) ||
                    $0.rawGroup.lowercased().contains(q)
            }
        }

        switch selectedCategory {
        case .all:
            return repository.channels
        case .favorites:
            return repository.channels.filter { prefs.isFavorite($0.stableKey) }
        default:
            return repository.channels.filter { $0.category == selectedCategory }
        }
    }

    private var lastWatchedChannel: Channel? {
        guard let key = prefs.lastChannelKey else { return nil }
        return repository.channels.first(where: { $0.stableKey == key })
    }

    private var columns: [GridItem] {
        let count = (sizeClass == .regular) ? 4 : 2
        return Array(repeating: GridItem(.flexible(), spacing: 12), count: count)
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            VStack(spacing: 0) {
                headerView
                if showSearch {
                    searchBar
                }
                categoryStrip
                Divider().background(Theme.divider)

                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        if let last = lastWatchedChannel, searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            continueWatchingBanner(last)
                        }

                        HStack {
                            if !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                Text(L10n.format("search_heading", lang: lang, searchText))
                                    .font(.headline)
                                    .foregroundColor(Theme.textPrimary)
                            } else {
                                Text(L10n.format("category_heading", lang: lang, selectedCategory.localizedName(lang)))
                                    .font(.headline)
                                    .foregroundColor(Theme.textPrimary)
                            }
                            Spacer()
                            Text("\(filteredChannels.count)")
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(Theme.accentFocus)
                        }
                        .padding(.horizontal, 16)

                        if filteredChannels.isEmpty {
                            emptyState
                        } else {
                            LazyVGrid(columns: columns, spacing: 12) {
                                ForEach(Array(filteredChannels.enumerated()), id: \.element.id) { index, ch in
                                    ChannelCardView(
                                        channel: ch,
                                        isFavorite: prefs.isFavorite(ch.stableKey),
                                        lang: lang,
                                        onTap: {
                                            let title = currentListTitle()
                                            onPlayChannel(filteredChannels, index, title)
                                        },
                                        onToggleFavorite: {
                                            let added = prefs.toggleFavorite(ch.stableKey)
                                            showToast(
                                                L10n.format(
                                                    added ? "toast_fav_added" : "toast_fav_removed",
                                                    lang: lang,
                                                    ch.name
                                                )
                                            )
                                        }
                                    )
                                }
                            }
                            .padding(.horizontal, 16)
                            .padding(.bottom, 28)
                        }
                    }
                    .padding(.top, 14)
                }
            }
            .background(Theme.bgPrimary)

            if let toastText {
                Text(toastText)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(Theme.textDark)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(Theme.accentFocus)
                    .clipShape(Capsule())
                    .shadow(radius: 8)
                    .padding(.bottom, 20)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .sheet(isPresented: $showVoiceSheet) {
            VoiceSearchSheet(lang: lang) { spoken in
                handleVoiceQuery(spoken)
            }
            .presentationDetents([.medium])
        }
        .sheet(isPresented: $showSettings) {
            SettingsSheet(onShowToast: showToast)
                .environmentObject(prefs)
                .environmentObject(repository)
        }
        .sheet(isPresented: $showUpdates) {
            PlaylistUpdateSheet(onShowToast: showToast)
                .environmentObject(prefs)
                .environmentObject(repository)
        }
        .confirmationDialog(
            L10n.string("video_quality_title", lang: lang),
            isPresented: $showQualityPicker,
            titleVisibility: .visible
        ) {
            ForEach(QualityMode.allCases) { mode in
                Button(mode.localizedLabel(lang)) {
                    prefs.qualityMode = mode
                    showToast(L10n.format("toast_quality_set", lang: lang, mode.localizedShortLabel(lang)))
                }
            }
            Button(L10n.string("voice_btn_cancel", lang: lang), role: .cancel) {}
        }
    }

    private var headerView: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(Theme.accentFocus)
                        .frame(width: 40, height: 40)
                    Image(systemName: "play.tv.fill")
                        .font(.system(size: 19, weight: .bold))
                        .foregroundColor(Theme.bgPrimary)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(L10n.string("app_name", lang: lang))
                        .font(.title3.weight(.bold))
                        .foregroundColor(Theme.textPrimary)
                    Text(L10n.format("app_subtitle_count", lang: lang, repository.channels.count))
                        .font(.caption)
                        .foregroundColor(Theme.textSecondary)
                        .lineLimit(1)
                }

                Spacer()
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    headerChip(icon: "magnifyingglass", title: L10n.string("btn_search", lang: lang), active: showSearch) {
                        withAnimation(.easeInOut(duration: 0.2)) {
                            showSearch.toggle()
                            if !showSearch { searchText = "" }
                        }
                    }

                    headerChip(icon: "mic.fill", title: L10n.string("cd_voice_search", lang: lang), active: false) {
                        showVoiceSheet = true
                    }

                    headerChip(
                        icon: "slider.horizontal.3",
                        title: L10n.format("quality_button", lang: lang, prefs.qualityMode.localizedShortLabel(lang)),
                        active: false
                    ) {
                        showQualityPicker = true
                    }

                    headerChip(icon: "arrow.triangle.2.circlepath", title: L10n.string("btn_update", lang: lang), active: repository.isRefreshing) {
                        showUpdates = true
                    }

                    headerChip(icon: "gearshape.fill", title: L10n.string("cd_settings", lang: lang), active: false) {
                        showSettings = true
                    }
                }
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .background(Theme.bgSecondary)
    }

    private func headerChip(icon: String, title: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 13, weight: .semibold))
                Text(title)
                    .font(.system(size: 13, weight: .semibold))
            }
            .foregroundColor(active ? Theme.textDark : Theme.textPrimary)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(active ? Theme.accentFocus : Theme.bgPillInactive)
            .clipShape(Capsule())
            .overlay(
                Capsule()
                    .stroke(active ? Theme.accentFocus : Theme.divider, lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }

    private var searchBar: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass")
                .foregroundColor(Theme.textMuted)
            TextField(L10n.string("search_hint", lang: lang), text: $searchText)
                .foregroundColor(Theme.textPrimary)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
            if !searchText.isEmpty {
                Button {
                    searchText = ""
                } label: {
                    Text(L10n.string("btn_clear", lang: lang))
                        .font(.caption.weight(.semibold))
                        .foregroundColor(Theme.accentFocus)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Theme.bgCard)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(Theme.accentFocus.opacity(0.6), lineWidth: 1)
        )
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(Theme.bgSecondary)
    }

    private var categoryStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(ChannelCategory.allCases) { category in
                    let isSelected = (category == selectedCategory && searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    Button {
                        selectedCategory = category
                        searchText = ""
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: category.symbolName)
                                .font(.system(size: 12, weight: .semibold))
                            Text(category.localizedName(lang))
                                .font(.system(size: 13, weight: .semibold))
                        }
                        .foregroundColor(isSelected ? Theme.textDark : Theme.textSecondary)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(isSelected ? Theme.accentFocus : Theme.bgPillInactive)
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
        }
        .background(Theme.bgSecondary)
    }

    private func continueWatchingBanner(_ channel: Channel) -> some View {
        Button {
            if let idx = repository.channels.firstIndex(where: { $0.stableKey == channel.stableKey }) {
                onPlayChannel(repository.channels, idx, ChannelCategory.all.localizedName(lang))
            }
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(Theme.accentFocus)
                        .frame(width: 44, height: 44)
                    Image(systemName: "play.fill")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(Theme.bgPrimary)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(L10n.string("continue_watching", lang: lang).uppercased())
                        .font(.system(size: 11, weight: .bold))
                        .foregroundColor(Theme.accentFocus)
                    Text(channel.name)
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(Theme.textPrimary)
                        .lineLimit(1)
                    Text(L10n.format("continue_meta", lang: lang, channel.category.localizedName(lang)))
                        .font(.caption)
                        .foregroundColor(Theme.textSecondary)
                        .lineLimit(1)
                }

                Spacer()

                Text(L10n.format("ch_badge", lang: lang, channel.number))
                    .font(.caption.weight(.bold))
                    .foregroundColor(Theme.textPrimary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(Theme.bgPillSelected)
                    .clipShape(Capsule())
            }
            .padding(14)
            .background(
                LinearGradient(
                    colors: [Theme.bgCardFocused, Theme.bgCard],
                    startPoint: .leading,
                    endPoint: .trailing
                )
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(Theme.accentFocus.opacity(0.65), lineWidth: 1.2)
            )
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
        .padding(.horizontal, 16)
    }

    private var emptyState: some View {
        VStack(spacing: 12) {
            Image(systemName: selectedCategory == .favorites ? "star.slash" : "tv.slash")
                .font(.system(size: 40))
                .foregroundColor(Theme.textMuted)
            Text(
                L10n.string(
                    selectedCategory == .favorites ? "no_favorites_yet" : "no_channels_in_category",
                    lang: lang
                )
            )
            .font(.subheadline)
            .foregroundColor(Theme.textSecondary)
            .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 60)
        .padding(.horizontal, 24)
    }

    private func currentListTitle() -> String {
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !q.isEmpty { return q }
        return selectedCategory.localizedName(lang)
    }

    private func handleVoiceQuery(_ spoken: String) {
        let action = VoiceQueryMatcher.resolve(spoken, channels: repository.channels)
        switch action {
        case .playChannel(let ch):
            if let idx = repository.channels.firstIndex(where: { $0.streamUrl == ch.streamUrl }) {
                showToast(L10n.format("voice_opening_channel", lang: lang, ch.name))
                onPlayChannel(repository.channels, idx, ChannelCategory.all.localizedName(lang))
            }
        case .tuneNumber(let num):
            if let idx = repository.channels.firstIndex(where: { $0.number == num }) {
                onPlayChannel(repository.channels, idx, ChannelCategory.all.localizedName(lang))
            }
        case .openCategory(let cat):
            searchText = ""
            selectedCategory = cat
        case .filterQuery(let query):
            showSearch = true
            searchText = query
            showToast(L10n.format("voice_showing_results", lang: lang, query))
        }
    }

    private func showToast(_ text: String) {
        withAnimation(.easeInOut(duration: 0.2)) {
            toastText = text
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.4) {
            if toastText == text {
                withAnimation(.easeInOut(duration: 0.25)) {
                    toastText = nil
                }
            }
        }
    }
}
