import SwiftUI
import SimpleXChat

struct KilimLanguagePicker: View {
    @AppStorage(TekiliLanguage.preference, store: groupDefaults) private var choice = "ku"

    var body: some View {
        Picker(selection: $choice) {
            Text("language_system").tag(TekiliLanguage.system)
            ForEach(TekiliLanguage.languages.indices, id: \.self) { index in
                let (code, name) = TekiliLanguage.languages[index]
                Text(verbatim: name).tag(code)
            }
        } label: {
            Label("Language", systemImage: "globe")
        }
        .pickerStyle(.menu)
    }
}

func NSLocalizedString(_ key: String, comment: String) -> String {
    TekiliLanguage.string(key)
}
