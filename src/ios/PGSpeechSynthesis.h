#import <Cordova/CDVPlugin.h>
#import <AVFoundation/AVFoundation.h>

/**
 * iOS side of window.speechSynthesis (same JS API and events as the Android side).
 *
 * WKWebView's own speechSynthesis lists only Apple's system voices (WebKit keeps a voice only when
 * `isSystemVoice`), so voices of Speech Synthesis Provider extensions (iOS 17+, e.g. Piper voices)
 * never reach a page. AVSpeechSynthesisVoice.speechVoices() lists them, and every downloaded
 * Enhanced / Premium voice, so the app speaks through AVSpeechSynthesizer directly.
 */
@interface PGSpeechSynthesis : CDVPlugin <AVSpeechSynthesizerDelegate>

- (void)startup:(CDVInvokedUrlCommand *)command;
- (void)speak:(CDVInvokedUrlCommand *)command;
- (void)cancel:(CDVInvokedUrlCommand *)command;
- (void)pause:(CDVInvokedUrlCommand *)command;
- (void)resume:(CDVInvokedUrlCommand *)command;
/** Opens the app's page in Settings (public UIApplicationOpenSettingsURLString), e.g. to get better voices. */
- (void)openSettings:(CDVInvokedUrlCommand *)command;

@end
