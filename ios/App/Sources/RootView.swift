import SailCore
import SwiftUI

/// The layout depends only on the size of the window, never on the device.
enum LayoutKind {
    case wide, medium, compact

    init(size: CGSize) {
        if size.width >= 900 && size.height >= 500 { self = .wide }
        else if size.width >= 600 { self = .medium }
        else { self = .compact }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @AppStorage(Appearance.key) private var appearance = Appearance.automatic
    @AppStorage("knowsLongPress") private var knowsLongPress = false
    @State private var recenterCount = 0
    @State private var isPanelOpen = true
    @State private var sheetPosition = SheetPosition.middle
    @State private var showsSyncDetails = false

    var body: some View {
        GeometryReader { proxy in
            let layout = LayoutKind(size: proxy.size)
            let panelWidth = layout == .wide ? min(460, proxy.size.width * 0.38) : min(380, proxy.size.width * 0.48)
            let sidePanelVisible = layout == .wide || (layout == .medium && isPanelOpen)
            let sheetHeight = sheetPosition.height(in: proxy.size.height, extra: sheetExtra)

            // The same map stays on screen in every layout, so resizing keeps its position.
            ZStack(alignment: .topLeading) {
                MapView(boat: model.position?.coordinate, chosen: model.chosenPoint, area: model.place == nil ? nil : model.forecast?.grid,
                        isDark: colorScheme == .dark, language: Language.shared.mapLanguage, insets: mapInsets(layout, panelWidth, sidePanelVisible, sheetHeight),
                        recenterCount: recenterCount) { point in
                    knowsLongPress = true
                    model.choose(point)
                }
                    .ignoresSafeArea()

                if layout == .compact {
                    controls(layout)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .padding(.bottom, min(sheetHeight, proxy.size.height * 0.6))
                    BottomPanel(position: $sheetPosition, height: proxy.size.height, extra: sheetExtra, bottomInset: proxy.safeAreaInsets.bottom) {
                        chosenHeader
                    } content: {
                        panel
                    }
                } else {
                    controls(layout)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .padding(.trailing, sidePanelVisible ? panelWidth : 0)
                    if sidePanelVisible {
                        VStack(spacing: 0) {
                            chosenHeader
                            ScrollView { panel.padding(.bottom, 16) }
                        }
                            .frame(width: panelWidth)
                            .frame(maxHeight: .infinity)
                            .background(Palette.panel, ignoresSafeAreaEdges: [.vertical, .trailing])
                            .frame(maxWidth: .infinity, alignment: .trailing)
                            .transition(.move(edge: .trailing))
                    }
                }
            }
        }
        .foregroundStyle(Palette.text)
        .tint(Palette.action)
        .sheet(isPresented: $showsSyncDetails) { SyncDetailsView() }
    }

    /// The smallest panel grows with the name of the chosen point, so the numbers stay visible.
    private var sheetExtra: CGFloat { model.chosenPoint == nil ? 0 : ChosenPlaceHeader.height }

    private var panel: some View { NowPanel { showsSyncDetails = true } }

    @ViewBuilder private var chosenHeader: some View {
        if model.chosenPoint != nil { ChosenPlaceHeader(close: returnToBoat) }
    }

    private func returnToBoat() {
        model.returnToBoat()
        recenterCount += 1
    }

    private func mapInsets(_ layout: LayoutKind, _ panel: CGFloat, _ visible: Bool, _ sheet: CGFloat) -> EdgeInsets {
        layout == .compact
            ? EdgeInsets(top: 60, leading: 0, bottom: sheetPosition == .full ? 0 : sheet, trailing: 0)
            : EdgeInsets(top: 0, leading: 0, bottom: 0, trailing: visible ? panel : 0)
    }

    private func controls(_ layout: LayoutKind) -> some View {
        VStack {
            HStack(alignment: .top) {
                Spacer()
                if layout == .medium {
                    MapButton(image: Image(systemName: isPanelOpen ? "sidebar.trailing" : "list.bullet.rectangle"),
                              label: isPanelOpen ? "panel.hide" : "panel.show") {
                        withAnimation(.snappy(duration: 0.2)) { isPanelOpen.toggle() }
                    }
                    .accessibilityIdentifier("toggle-panel")
                }
            }
            .containerCornerOffset(.leading, sizeToFit: true) // Clears the iPad window buttons.
            Spacer()
            if !knowsLongPress, model.chosenPoint == nil, !model.hours.isEmpty {
                Button { knowsLongPress = true } label: {
                    HStack(spacing: 8) {
                        Text("map.hint").multilineTextAlignment(.leading)
                        Image(systemName: "xmark")
                    }
                    .label()
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background { Capsule().fill(Palette.panel).shadow(color: .black.opacity(0.25), radius: 4, y: 1) }
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("map-hint")
            }
            HStack(spacing: 12) {
                // One tap between sun and night, without opening settings.
                MapButton(image: Image(colorScheme == .dark ? "sun-fill" : "moon-fill"),
                          label: colorScheme == .dark ? "appearance.toLight" : "appearance.toDark") {
                    appearance = colorScheme == .dark ? .light : .dark
                }
                .accessibilityIdentifier("toggle-appearance")
                MapButton(image: Image(systemName: "gearshape.fill"), label: "settings.open") { showsSyncDetails = true }
                    .accessibilityIdentifier("open-details")
                Spacer()
                MapButton(image: Image("crosshair-simple-bold"), label: "map.recenter") { returnToBoat() }
                    .accessibilityIdentifier("recenter")
            }
        }
        .padding(12)
    }
}

struct MapButton: View {
    let image: Image
    let label: LocalizedStringKey
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            image
                .resizable().scaledToFit()
                .frame(width: 28, height: 28)
                .foregroundStyle(Palette.action)
                .frame(width: 60, height: 60)
                .background { Circle().fill(Palette.panel).shadow(color: .black.opacity(0.25), radius: 4, y: 1) }
        }
        .accessibilityLabel(label)
    }
}

enum SheetPosition: CaseIterable {
    case peek, middle, full

    func height(in total: CGFloat, extra: CGFloat) -> CGFloat {
        switch self {
        case .peek: min(196 + extra, total * 0.5)
        case .middle: total * 0.56
        case .full: total * 0.92
        }
    }
}

/// Bottom panel dragged between three heights. The map behind stays usable.
struct BottomPanel<Header: View, Content: View>: View {
    @Binding var position: SheetPosition
    let height: CGFloat
    let extra: CGFloat
    let bottomInset: CGFloat
    @ViewBuilder let header: Header
    @ViewBuilder let content: Content
    @GestureState private var drag: CGFloat = 0

    var body: some View {
        let current = min(max(position.height(in: height, extra: extra) - drag, 120), height * 0.94)
        VStack(spacing: 0) {
            Capsule()
                .fill(Palette.line)
                .frame(width: 48, height: 6)
                .frame(maxWidth: .infinity, minHeight: 32)
                .contentShape(.rect)
                .gesture(
                    DragGesture(coordinateSpace: .global)
                        .updating($drag) { value, state, _ in state = value.translation.height }
                        .onEnded { value in
                            let target = position.height(in: height, extra: extra) - value.predictedEndTranslation.height
                            withAnimation(.snappy(duration: 0.25)) {
                                position = SheetPosition.allCases.min {
                                    abs($0.height(in: height, extra: extra) - target) < abs($1.height(in: height, extra: extra) - target)
                                }!
                            }
                        })
                .onTapGesture { withAnimation(.snappy(duration: 0.25)) { position = position == .middle ? .peek : .middle } }
                .accessibilityElement()
                .accessibilityLabel("panel.handle")
                .accessibilityAddTraits(.isButton)
                .accessibilityIdentifier("panel-handle")
            header
            ScrollView { content.padding(.bottom, bottomInset + 16) }
        }
        .frame(height: current + bottomInset, alignment: .top)
        .frame(maxWidth: .infinity)
        .background {
            UnevenRoundedRectangle(topLeadingRadius: 22, topTrailingRadius: 22)
                .fill(Palette.panel)
                .shadow(color: .black.opacity(0.25), radius: 8)
        }
        .frame(maxHeight: .infinity, alignment: .bottom)
        .ignoresSafeArea(edges: .bottom)
    }
}
