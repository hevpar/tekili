//
//  CallSettings.swift
//  SimpleX (iOS)
//
//  Created by Evgeny on 27/05/2022.
//  Copyright © 2022 SimpleX Chat. All rights reserved.
//

import SwiftUI
import SimpleXChat

struct CallSettings: View {
    var body: some View {
        List {
            Section("Calls") {
                Text("WebRTC voice and video calls are unavailable because their connections cannot be routed through Têkilî's embedded Tor transport.")
                Text("Bêtêl push-to-talk is not yet available on iOS.")
                    .foregroundColor(.secondary)
            }
        }
    }
}

func textListItem(_ n: String, _ text: LocalizedStringKey) -> some View {
    ZStack(alignment: .topLeading) {
        Text(n)
        Text(text).frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 20)
    }
}

struct CallSettings_Previews: PreviewProvider {
    static var previews: some View {
        CallSettings()
    }
}
