/// WearSync's own watch faces, which are in the watch app. Written by wear-os/watchface/face.py.
public enum FaceDesign: String, CaseIterable, Identifiable, Sendable {
    case essential
    case bold
    case analog
    case rings
    case nightred
    case instrument
    case tactical
    case desert
    case cockpit
    case prestige
    case stealth
    case expedition
    case hybrid
    case aurora
    case dunes
    case ocean
    case nebula
    case synthwave
    case contours
    case forest
    case moon
    case seigaiha
    case marble
    case rain
    case pixels
    case fluid
    case ember
    case lagoon
    case spectrum
    case orbit
    case radar
    case lcd
    case dress
    case diver
    case pilot
    case bauhaus
    case roman
    case carbon
    case emerald
    case rose

    public var id: String { rawValue }

    public func title(isFrench: Bool) -> String {
        switch self {
        case .essential: isFrench ? "WearSync" : "WearSync"
        case .bold: isFrench ? "WearSync Géant" : "WearSync Large"
        case .analog: isFrench ? "WearSync Aiguilles" : "WearSync Hands"
        case .rings: isFrench ? "WearSync Anneaux" : "WearSync Rings"
        case .nightred: isFrench ? "Nuit rouge" : "Red night"
        case .instrument: isFrench ? "Instrument" : "Instrument"
        case .tactical: isFrench ? "Tactique" : "Tactical"
        case .desert: isFrench ? "Désert" : "Desert"
        case .cockpit: isFrench ? "Cockpit" : "Cockpit"
        case .prestige: isFrench ? "Prestige" : "Prestige"
        case .stealth: isFrench ? "Furtif" : "Stealth"
        case .expedition: isFrench ? "Expédition" : "Expedition"
        case .hybrid: isFrench ? "Hybride" : "Hybrid"
        case .aurora: isFrench ? "Aurore boréale" : "Northern lights"
        case .dunes: isFrench ? "Dunes" : "Dunes"
        case .ocean: isFrench ? "Océan" : "Ocean"
        case .nebula: isFrench ? "Nébuleuse" : "Nebula"
        case .synthwave: isFrench ? "Synthwave" : "Synthwave"
        case .contours: isFrench ? "Relief" : "Contours"
        case .forest: isFrench ? "Forêt" : "Forest"
        case .moon: isFrench ? "Lune" : "Moon"
        case .seigaiha: isFrench ? "Japon" : "Japan"
        case .marble: isFrench ? "Marbre" : "Marble"
        case .rain: isFrench ? "Code" : "Code"
        case .pixels: isFrench ? "Pixels" : "Pixels"
        case .fluid: isFrench ? "Soie" : "Silk"
        case .ember: isFrench ? "Braise" : "Ember"
        case .lagoon: isFrench ? "Lagon" : "Lagoon"
        case .spectrum: isFrench ? "Spectre" : "Spectrum"
        case .orbit: isFrench ? "Orbite" : "Orbit"
        case .radar: isFrench ? "Radar" : "Radar"
        case .lcd: isFrench ? "Rétro" : "Retro"
        case .dress: isFrench ? "Soirée" : "Evening"
        case .diver: isFrench ? "Plongée" : "Diver"
        case .pilot: isFrench ? "Pilote" : "Pilot"
        case .bauhaus: isFrench ? "Bauhaus" : "Bauhaus"
        case .roman: isFrench ? "Romain" : "Roman"
        case .carbon: isFrench ? "Carbone" : "Carbon"
        case .emerald: isFrench ? "Émeraude" : "Emerald"
        case .rose: isFrench ? "Or rose" : "Rose gold"
        }
    }
}
