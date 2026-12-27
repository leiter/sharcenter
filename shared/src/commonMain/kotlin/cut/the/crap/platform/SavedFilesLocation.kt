package cut.the.crap.platform

import org.jetbrains.compose.resources.StringResource

/**
 * Where [FileAccess.saveToDownloads] puts files, in words a user can follow to find them again —
 * "Downloads" on Android and desktop, the app's folder in the Files app on iOS (which has no
 * Downloads folder). Used where finding the file matters, such as the identity file export.
 */
expect val savedFilesLocation: StringResource
