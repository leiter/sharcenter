package cut.the.crap.platform

import org.jetbrains.compose.resources.StringResource
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.saved_files_location_ios_files

/** The Documents folder, shown in Files because Info.plist sets `UIFileSharingEnabled`. */
actual val savedFilesLocation: StringResource = Res.string.saved_files_location_ios_files
