import SwiftUI

struct PlayerView: View {
    @EnvironmentObject private var prefs: PrefsManager
    @EnvironmentObject private var repository: ChannelRepository
    @Environment(\.dismiss) private var dismiss

    let initialPlaylist: [Channel]
    let initialIndex: Int
    let listTitle: String

    @StateObject private var controller = StreamPlayerController()
    @State private var playlist: [Channel] = []
    @State private var currentIndex = 0
    @State private var activeChannelOverride: Channel?

    @State private var showOsd = true
    @State private var hideOsdWorkItem: DispatchWorkItem?
    @State private var showDrawer = false
    @State private var drawerSearch = ""
    @State private var showQualityPicker = false
    @State private var showVoiceSheet = false
    @State private var clockText = ""
    @State private var toastText: String?

    private var lang: String { prefs.appLanguage }

    private var currentChannel: Channel? {
        if let activeChannelOverride { return activeChannelOverride }
        guard playlist.indices.contains(currentIndex) else { return nil }
        return playlist[currentIndex]
    }

    private var drawerChannels: [Channel] {
        let q = drawerSearch.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return playlist }
        return playlist.filter {
            $0.name.lowercased().contains(q) || "\($0.number)" == q || $0.category.matchesSearch(q)
        }
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            PlayerSurfaceView(player: controller.player)
                .ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture {
                    toggleOsd()
                }
                .gesture(
                    DragGesture(minimumDistance: 45)
                        .onEnded { value in
                            guard !showDrawer else { return }
                            if abs(value.translation.height) > abs(value.translation.width) {
                                if value.translation.height < -45 {
                                    nextChannel()
                                } else if value.translation.height > 45 {
                                    prevChannel()
                                }
                            } else if value.translation.width > 70 {
                                withAnimation(.easeInOut(duration: 0.22)) {
                                    showDrawer = true
                                }
                            }
                        }
                )

            if controller.isLoading, controller.errorText == nil {
                VStack(spacing: 12) {
                    ProgressView()
                        .scaleEffect(1.3)
                        .tint(Theme.accentFocus)
                    Text(controller.statusText)
                        .font(.subheadline.weight(.medium))
                        .foregroundColor(Theme.textPrimary)
                        .multilineTextAlignment(.center)
                }
                .padding(.horizontal, 24)
                .padding(.vertical, 18)
                .background(Theme.bgOsdPanel)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }

            if let err = controller.errorText, let ch = currentChannel {
                VStack(spacing: 12) {
                    Image(systemName: "wifi.exclamationmark")
                        .font(.system(size: 32))
                        .foregroundColor(Theme.accentFocus)
                    Text(L10n.format("channel_unavailable_named", lang: lang, ch.name))
                        .font(.headline)
                        .foregroundColor(Theme.textPrimary)
                        .multilineTextAlignment(.center)
                    Text(err)
                        .font(.subheadline)
                        .foregroundColor(Theme.textSecondary)
                        .multilineTextAlignment(.center)

                    HStack(spacing: 12) {
                        Button {
                            playChannel(ch, resetRetry: true)
                        } label: {
                            Label(L10n.string("btn_retry", lang: lang), systemImage: "arrow.clockwise")
                                .font(.subheadline.weight(.bold))
                                .foregroundColor(Theme.textDark)
                                .padding(.horizontal, 16)
                                .padding(.vertical, 10)
                                .background(Theme.accentFocus)
                                .clipShape(Capsule())
                        }

                        Button {
                            nextChannel()
                        } label: {
                            Label(L10n.string("btn_next_channel", lang: lang), systemImage: "forward.fill")
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(Theme.textPrimary)
                                .padding(.horizontal, 16)
                                .padding(.vertical, 10)
                                .background(Theme.bgPillSelected)
                                .clipShape(Capsule())
                        }
                    }
                    .padding(.top, 4)
                }
                .padding(24)
                .frame(maxWidth: 360)
                .background(Theme.bgOsdPanel)
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .stroke(Theme.divider, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                .padding(.horizontal, 20)
            }

            if showOsd, let ch = currentChannel {
                osdOverlay(for: ch)
                    .transition(.opacity)
            }

            if let toastText {
                VStack {
                    Spacer()
                    Text(toastText)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(Theme.textDark)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 9)
                        .background(Theme.accentFocus)
                        .clipShape(Capsule())
                        .padding(.bottom, showOsd ? 130 : 28)
                }
                .allowsHitTesting(false)
            }

            if showDrawer {
                channelDrawerOverlay
                    .transition(.move(edge: .leading))
            }
        }
        .statusBarHidden(!showOsd && !showDrawer)
        .onAppear {
            playlist = initialPlaylist.isEmpty ? repository.channels : initialPlaylist
            if !playlist.isEmpty {
                currentIndex = min(max(0, initialIndex), playlist.count - 1)
                playIndex(currentIndex)
            }
            updateClock()
            scheduleHideOsd()
        }
        .onDisappear {
            hideOsdWorkItem?.cancel()
            controller.stop()
        }
        .onChange(of: controller.backupToast) { msg in
            if let msg {
                showToast(msg)
                controller.backupToast = nil
            }
        }
        .confirmationDialog(
            qualitySheetTitle,
            isPresented: $showQualityPicker,
            titleVisibility: .visible
        ) {
            ForEach(QualityMode.allCases) { mode in
                Button(mode.localizedLabel(lang)) {
                    prefs.qualityMode = mode
                    controller.applyQuality(mode)
                    showToast(L10n.format("toast_quality_set", lang: lang, mode.localizedShortLabel(lang)))
                    scheduleHideOsd()
                }
            }
            Button(L10n.string("voice_btn_cancel", lang: lang), role: .cancel) {}
        }
        .sheet(isPresented: $showVoiceSheet) {
            VoiceSearchSheet(lang: lang) { spoken in
                handleVoiceQuery(spoken)
            }
            .presentationDetents([.medium])
        }
    }

    private var qualitySheetTitle: String {
        if controller.detectedHeight > 0 {
            return L10n.format(
                "quality_now_playing",
                lang: lang,
                "\(controller.detectedHeight)p",
                prefs.qualityMode.localizedShortLabel(lang)
            )
        }
        return L10n.format("quality_mode_only", lang: lang, prefs.qualityMode.localizedShortLabel(lang))
    }

    private func osdOverlay(for channel: Channel) -> some View {
        VStack {
            // Top bar
            HStack(spacing: 12) {
                Button {
                    dismiss()
                } label: {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(Theme.textPrimary)
                        .frame(width: 38, height: 38)
                        .background(Theme.bgOsdPanel)
                        .clipShape(Circle())
                }

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Circle()
                            .fill(Theme.accentLive)
                            .frame(width: 7, height: 7)
                        Text(L10n.string("live_badge", lang: lang))
                            .font(.system(size: 11, weight: .bold))
                            .foregroundColor(Theme.accentLive)
                        Text("•")
                            .foregroundColor(Theme.textMuted)
                        Text(L10n.format("ch_badge", lang: lang, channel.number))
                            .font(.system(size: 11, weight: .bold))
                            .foregroundColor(Theme.accentFocus)
                    }
                    Text(channel.name)
                        .font(.headline.weight(.bold))
                        .foregroundColor(Theme.textPrimary)
                        .lineLimit(1)
                }

                Spacer()

                if !clockText.isEmpty {
                    Text(clockText)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(Theme.textSecondary)
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 14)
            .padding(.bottom, 22)
            .background(
                LinearGradient(
                    colors: [Color.black.opacity(0.82), Color.clear],
                    startPoint: .top,
                    endPoint: .bottom
                )
            )

            Spacer()

            // Bottom scrollable control bar
            VStack(spacing: 10) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        osdButton(icon: "backward.fill", label: L10n.string("btn_prev", lang: lang)) {
                            prevChannel()
                        }
                        osdButton(icon: "forward.fill", label: L10n.string("btn_next", lang: lang)) {
                            nextChannel()
                        }
                        osdButton(icon: "list.bullet", label: L10n.string("btn_channels", lang: lang)) {
                            hideOsdWorkItem?.cancel()
                            withAnimation(.easeInOut(duration: 0.22)) {
                                showDrawer = true
                            }
                        }

                        let qualityBadge: String = {
                            let mode = prefs.qualityMode.localizedShortLabel(lang)
                            if controller.detectedHeight > 0 {
                                return "\(mode) • \(controller.detectedHeight)p"
                            }
                            return mode
                        }()
                        osdButton(icon: "slider.horizontal.3", label: qualityBadge) {
                            showQualityPicker = true
                        }

                        let isFav = prefs.isFavorite(channel.stableKey)
                        osdButton(
                            icon: isFav ? "star.fill" : "star",
                            label: L10n.string(isFav ? "btn_favorited" : "btn_favorite", lang: lang),
                            tint: isFav ? Theme.accentStar : Theme.textPrimary
                        ) {
                            let added = prefs.toggleFavorite(channel.stableKey)
                            showToast(L10n.format(added ? "toast_fav_added" : "toast_fav_removed", lang: lang, channel.name))
                            scheduleHideOsd()
                        }

                        osdButton(
                            icon: controller.isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill",
                            label: controller.isMuted ? "Muted" : "Audio"
                        ) {
                            controller.toggleMute()
                            scheduleHideOsd()
                        }
                    }
                    .padding(.horizontal, 16)
                }
            }
            .padding(.top, 28)
            .padding(.bottom, 18)
            .background(
                LinearGradient(
                    colors: [Color.clear, Color.black.opacity(0.86)],
                    startPoint: .top,
                    endPoint: .bottom
                )
            )
        }
    }

    private func osdButton(icon: String, label: String, tint: Color = Theme.textPrimary, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 13, weight: .semibold))
                Text(label)
                    .font(.system(size: 13, weight: .semibold))
            }
            .foregroundColor(tint)
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(Theme.bgOsdPanel)
            .overlay(
                Capsule()
                    .stroke(Theme.divider, lineWidth: 1)
            )
            .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    private var channelDrawerOverlay: some View {
        ZStack(alignment: .leading) {
            Color.black.opacity(0.55)
                .ignoresSafeArea()
                .onTapGesture {
                    withAnimation(.easeInOut(duration: 0.2)) {
                        showDrawer = false
                    }
                    scheduleHideOsd()
                }

            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text(L10n.format("drawer_title_count", lang: lang, listTitle, playlist.count))
                        .font(.headline.weight(.bold))
                        .foregroundColor(Theme.textPrimary)
                    Spacer()
                    Button {
                        showVoiceSheet = true
                    } label: {
                        Image(systemName: "mic.fill")
                            .foregroundColor(Theme.accentFocus)
                            .padding(8)
                            .background(Theme.bgCard)
                            .clipShape(Circle())
                    }
                    Button {
                        withAnimation(.easeInOut(duration: 0.2)) {
                            showDrawer = false
                        }
                    } label: {
                        Image(systemName: "xmark")
                            .foregroundColor(Theme.textPrimary)
                            .padding(8)
                            .background(Theme.bgCard)
                            .clipShape(Circle())
                    }
                }

                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass")
                        .foregroundColor(Theme.textMuted)
                    TextField(L10n.string("drawer_search_hint", lang: lang), text: $drawerSearch)
                        .foregroundColor(Theme.textPrimary)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(Theme.bgCard)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                ScrollView {
                    LazyVStack(spacing: 6) {
                        ForEach(drawerChannels) { ch in
                            let isCurrent = (ch.streamUrl == currentChannel?.streamUrl)
                            Button {
                                if let idx = playlist.firstIndex(where: { $0.streamUrl == ch.streamUrl }) {
                                    playIndex(idx)
                                } else {
                                    playChannel(ch, resetRetry: true)
                                }
                                withAnimation(.easeInOut(duration: 0.2)) {
                                    showDrawer = false
                                }
                            } label: {
                                HStack(spacing: 10) {
                                    Text("\(ch.number)")
                                        .font(.caption.weight(.bold))
                                        .foregroundColor(isCurrent ? Theme.textDark : Theme.accentFocus)
                                        .frame(width: 34)
                                        .padding(.vertical, 4)
                                        .background(isCurrent ? Theme.accentFocus : Theme.accentFocusSoft)
                                        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))

                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(ch.name)
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundColor(Theme.textPrimary)
                                            .lineLimit(1)
                                        Text(ch.category.localizedName(lang))
                                            .font(.caption2)
                                            .foregroundColor(Theme.textMuted)
                                    }

                                    Spacer()

                                    if prefs.isFavorite(ch.stableKey) {
                                        Image(systemName: "star.fill")
                                            .font(.caption)
                                            .foregroundColor(Theme.accentStar)
                                    }
                                }
                                .padding(.horizontal, 10)
                                .padding(.vertical, 8)
                                .background(isCurrent ? Theme.bgCardFocused : Theme.bgCard.opacity(0.6))
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(14)
            .frame(maxWidth: 310)
            .frame(maxHeight: .infinity)
            .background(Theme.bgSecondary.opacity(0.97))
        }
    }

    private func playIndex(_ index: Int) {
        guard playlist.indices.contains(index) else { return }
        currentIndex = index
        activeChannelOverride = nil
        playChannel(playlist[index], resetRetry: true)
    }

    private func playChannel(_ channel: Channel, resetRetry: Bool) {
        prefs.lastChannelKey = channel.stableKey
        controller.play(
            channel: channel,
            quality: prefs.qualityMode,
            lang: lang,
            resetRetry: resetRetry,
            findBackup: { current, tried in
                repository.findSiblingBackup(for: current, excluding: tried)
            },
            onBackupSwitched: { backup in
                if let idx = playlist.firstIndex(where: { $0.streamUrl == backup.streamUrl }) {
                    currentIndex = idx
                    activeChannelOverride = nil
                } else {
                    activeChannelOverride = backup
                }
                prefs.lastChannelKey = backup.stableKey
            }
        )
        scheduleHideOsd()
    }

    private func nextChannel() {
        guard !playlist.isEmpty else { return }
        playIndex((currentIndex + 1) % playlist.count)
    }

    private func prevChannel() {
        guard !playlist.isEmpty else { return }
        playIndex((currentIndex - 1 + playlist.count) % playlist.count)
    }

    private func toggleOsd() {
        updateClock()
        withAnimation(.easeInOut(duration: 0.2)) {
            showOsd.toggle()
        }
        if showOsd {
            scheduleHideOsd()
        } else {
            hideOsdWorkItem?.cancel()
        }
    }

    private func scheduleHideOsd() {
        hideOsdWorkItem?.cancel()
        let item = DispatchWorkItem {
            if !showDrawer && controller.errorText == nil {
                withAnimation(.easeInOut(duration: 0.25)) {
                    showOsd = false
                }
            }
        }
        hideOsdWorkItem = item
        DispatchQueue.main.asyncAfter(deadline: .now() + 4.5, execute: item)
    }

    private func updateClock() {
        let formatter = DateFormatter()
        formatter.dateFormat = "hh:mm a"
        clockText = formatter.string(from: Date())
    }

    private func handleVoiceQuery(_ spoken: String) {
        let action = VoiceQueryMatcher.resolve(spoken, channels: repository.channels)
        switch action {
        case .playChannel(let ch):
            if let idx = playlist.firstIndex(where: { $0.streamUrl == ch.streamUrl }) {
                playIndex(idx)
            } else {
                activeChannelOverride = ch
                playChannel(ch, resetRetry: true)
            }
            showDrawer = false
        case .tuneNumber(let num):
            if let idx = playlist.firstIndex(where: { $0.number == num }) {
                playIndex(idx)
                showDrawer = false
            } else if let ch = repository.channels.first(where: { $0.number == num }) {
                activeChannelOverride = ch
                playChannel(ch, resetRetry: true)
                showDrawer = false
            }
        case .filterQuery(let query):
            drawerSearch = query
            showDrawer = true
        case .openCategory(let cat):
            drawerSearch = cat == .all ? "" : cat.localizedName(lang)
            showDrawer = true
        }
    }

    private func showToast(_ text: String) {
        withAnimation(.easeInOut(duration: 0.2)) {
            toastText = text
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) {
            if toastText == text {
                withAnimation(.easeInOut(duration: 0.25)) {
                    toastText = nil
                }
            }
        }
    }
}
