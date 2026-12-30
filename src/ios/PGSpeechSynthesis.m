#import "PGSpeechSynthesis.h"

@implementation PGSpeechSynthesis {
    AVSpeechSynthesizer *_synth;
    /** utterance → callback id of its speak() call; events go to that call only (as on Android). */
    NSMapTable<AVSpeechUtterance *, NSString *> *_pending;
    /** startup() callback, kept open: the voice list is sent again whenever it changes. */
    NSString *_startupCallbackId;
    BOOL _observingVoices;
}

- (void)pluginInitialize
{
    [super pluginInitialize];
    _pending = [NSMapTable mapTableWithKeyOptions:NSPointerFunctionsStrongMemory | NSPointerFunctionsObjectPointerPersonality
                                     valueOptions:NSPointerFunctionsStrongMemory];
}

- (AVSpeechSynthesizer *)synth
{
    if (!_synth) {
        _synth = [[AVSpeechSynthesizer alloc] init];
        _synth.delegate = self;
        // usesApplicationAudioSession stays YES: the app's Playback session (also set by the
        // AppInfo plugin while reading) keeps speech audible with the silent switch on.
    }
    return _synth;
}

#pragma mark - Voices

static NSString *PGQualityName(AVSpeechSynthesisVoice *voice)
{
    if (@available(iOS 16.0, *)) {
        if (voice.quality == AVSpeechSynthesisVoiceQualityPremium) {
            return @"premium";
        }
    }
    if (voice.quality == AVSpeechSynthesisVoiceQualityEnhanced) {
        return @"enhanced";
    }
    return @"default";
}

/**
 * Every voice the app may use: Apple's (compact, downloaded Enhanced / Premium) and those of
 * Speech Synthesis Provider extensions. Left out: novelty voices (Bad News, Bells …) and Personal
 * Voice (listed only after an authorization we never ask for).
 */
- (NSArray<NSDictionary *> *)voiceList
{
    NSMutableArray<NSDictionary *> *list = [NSMutableArray array];
    NSMutableDictionary<NSString *, NSString *> *defaultIdForLang = [NSMutableDictionary dictionary];
    for (AVSpeechSynthesisVoice *voice in [AVSpeechSynthesisVoice speechVoices]) {
        NSString *identifier = voice.identifier;
        NSString *lang = voice.language;
        if (identifier.length == 0 || lang.length == 0) {
            continue;
        }
        if (@available(iOS 17.0, *)) {
            if (voice.voiceTraits & (AVSpeechSynthesisVoiceTraitIsNoveltyVoice | AVSpeechSynthesisVoiceTraitIsPersonalVoice)) {
                continue;
            }
        }
        NSString *defaultId = defaultIdForLang[lang];
        if (!defaultId) {
            // The voice iOS itself would use for this language (Settings → Spoken Content).
            defaultId = [AVSpeechSynthesisVoice voiceWithLanguage:lang].identifier ?: @"";
            defaultIdForLang[lang] = defaultId;
        }
        [list addObject:@{
            @"voiceURI": identifier,
            @"name": voice.name.length ? voice.name : identifier,
            @"lang": lang,
            @"localService": @YES,
            @"default": @([identifier isEqualToString:defaultId]),
            @"quality": PGQualityName(voice),
        }];
    }
    return list;
}

- (void)sendVoices
{
    NSString *callbackId = _startupCallbackId;
    if (!callbackId) {
        return;
    }
    // speechVoices() can take a while (it loads the voice catalogue): not on the main thread.
    [self.commandDelegate runInBackground:^{
        NSArray *voices = [self voiceList];
        CDVPluginResult *result = [CDVPluginResult resultWithStatus:CDVCommandStatus_OK messageAsArray:voices];
        [result setKeepCallbackAsBool:YES];
        [self.commandDelegate sendPluginResult:result callbackId:callbackId];
    }];
}

- (void)availableVoicesDidChange:(NSNotification *)note
{
    dispatch_async(dispatch_get_main_queue(), ^{
        [self sendVoices];
    });
}

- (void)startup:(CDVInvokedUrlCommand *)command
{
    _startupCallbackId = command.callbackId;
    if (!_observingVoices) {
        if (@available(iOS 17.0, *)) {
            // A voice downloaded / deleted, or a provider extension installed / removed.
            [[NSNotificationCenter defaultCenter] addObserver:self
                                                     selector:@selector(availableVoicesDidChange:)
                                                         name:AVSpeechSynthesisAvailableVoicesDidChangeNotification
                                                       object:nil];
            _observingVoices = YES;
        }
    }
    [self sendVoices];
}

#pragma mark - Speaking

static NSString *PGString(id value)
{
    return [value isKindOfClass:[NSString class]] ? value : nil;
}

static float PGNumber(id value, float fallback)
{
    return [value isKindOfClass:[NSNumber class]] ? [value floatValue] : fallback;
}

/** Web Speech rate (0.1–10, 1 = normal) → AVSpeechUtterance rate, the way WebKit maps it. */
static float PGPlatformRate(float rate)
{
    if (rate <= 0) {
        rate = 1;
    }
    float platform = rate < 1
        ? rate * AVSpeechUtteranceDefaultSpeechRate
        : AVSpeechUtteranceDefaultSpeechRate + (rate - 1) * (AVSpeechUtteranceMaximumSpeechRate - AVSpeechUtteranceDefaultSpeechRate);
    return MAX(AVSpeechUtteranceMinimumSpeechRate, MIN(AVSpeechUtteranceMaximumSpeechRate, platform));
}

/** Like WebKit: the chosen voice, else the language's voice, else the device language's. */
static AVSpeechSynthesisVoice *PGVoiceFor(NSString *voiceURI, NSString *lang)
{
    AVSpeechSynthesisVoice *voice = voiceURI.length ? [AVSpeechSynthesisVoice voiceWithIdentifier:voiceURI] : nil;
    if (!voice) {
        voice = [AVSpeechSynthesisVoice voiceWithLanguage:(lang.length ? lang : [AVSpeechSynthesisVoice currentLanguageCode])];
    }
    return voice;
}

- (void)usePlaybackAudioSession
{
    // The default SoloAmbient category is muted by the silent switch. The AppInfo plugin sets
    // Playback while reading too; this covers apps without it. The synthesizer activates the session.
    AVAudioSession *session = [AVAudioSession sharedInstance];
    if (![session.category isEqualToString:AVAudioSessionCategoryPlayback]) {
        NSError *error = nil;
        [session setCategory:AVAudioSessionCategoryPlayback error:&error];
    }
}

- (void)speak:(CDVInvokedUrlCommand *)command
{
    id arg = command.arguments.count ? command.arguments[0] : nil;
    NSDictionary *utterance = [arg isKindOfClass:[NSDictionary class]] ? arg : nil;
    NSString *text = PGString(utterance[@"text"]);
    if (!text) {
        [self sendError:@"invalid-argument" callbackId:command.callbackId];
        return;
    }
    NSDictionary *voiceArg = [utterance[@"voice"] isKindOfClass:[NSDictionary class]] ? utterance[@"voice"] : nil;
    NSString *voiceURI = PGString(utterance[@"voiceURI"]) ?: PGString(voiceArg[@"voiceURI"]);
    NSString *lang = PGString(utterance[@"lang"]) ?: PGString(voiceArg[@"lang"]);

    AVSpeechUtterance *speech = [AVSpeechUtterance speechUtteranceWithString:text];
    speech.voice = PGVoiceFor(voiceURI, lang);
    speech.rate = PGPlatformRate(PGNumber(utterance[@"rate"], 1));
    speech.pitchMultiplier = MAX(0.5f, MIN(2.0f, PGNumber(utterance[@"pitch"], 1)));
    speech.volume = MAX(0.0f, MIN(1.0f, PGNumber(utterance[@"volume"], 1)));

    [self usePlaybackAudioSession];
    [_pending setObject:command.callbackId forKey:speech];
    CDVPluginResult *noResult = [CDVPluginResult resultWithStatus:CDVCommandStatus_NO_RESULT];
    [noResult setKeepCallbackAsBool:YES];
    [self.commandDelegate sendPluginResult:noResult callbackId:command.callbackId];
    // "start" comes from the delegate, when audio really begins.
    [[self synth] speakUtterance:speech];
}

- (void)cancel:(CDVInvokedUrlCommand *)command
{
    // End every queued utterance now; the delegate's late didCancel then finds nothing.
    NSArray<NSString *> *callbackIds = [[_pending objectEnumerator] allObjects];
    [_pending removeAllObjects];
    if (_synth) {
        [_synth stopSpeakingAtBoundary:AVSpeechBoundaryImmediate];
    }
    for (NSString *callbackId in callbackIds) {
        [self sendEvent:@{ @"type": @"end" } keep:NO callbackId:callbackId];
    }
    [self.commandDelegate sendPluginResult:[CDVPluginResult resultWithStatus:CDVCommandStatus_OK] callbackId:command.callbackId];
}

- (void)pause:(CDVInvokedUrlCommand *)command
{
    if (_synth) {
        [_synth pauseSpeakingAtBoundary:AVSpeechBoundaryImmediate];
    }
    [self.commandDelegate sendPluginResult:[CDVPluginResult resultWithStatus:CDVCommandStatus_OK] callbackId:command.callbackId];
}

- (void)resume:(CDVInvokedUrlCommand *)command
{
    if (_synth) {
        [_synth continueSpeaking];
    }
    [self.commandDelegate sendPluginResult:[CDVPluginResult resultWithStatus:CDVCommandStatus_OK] callbackId:command.callbackId];
}

- (void)openSettings:(CDVInvokedUrlCommand *)command
{
    // Only the public URL (App Review 2.5.1): it opens this app's page; the voices are under
    // Settings → Accessibility → Spoken Content → Voices, which the app tells the user.
    NSURL *url = [NSURL URLWithString:UIApplicationOpenSettingsURLString];
    NSString *callbackId = command.callbackId;
    [[UIApplication sharedApplication] openURL:url options:@{} completionHandler:^(BOOL success) {
        CDVPluginResult *result = [CDVPluginResult resultWithStatus:(success ? CDVCommandStatus_OK : CDVCommandStatus_ERROR)];
        [self.commandDelegate sendPluginResult:result callbackId:callbackId];
    }];
}

/** The page is reloading: its callbacks are gone, so is anything it queued. */
- (void)onReset
{
    [_pending removeAllObjects];
    if (_synth) {
        [_synth stopSpeakingAtBoundary:AVSpeechBoundaryImmediate];
    }
    _startupCallbackId = nil;
}

- (void)dispose
{
    if (_observingVoices) {
        [[NSNotificationCenter defaultCenter] removeObserver:self];
        _observingVoices = NO;
    }
    [_pending removeAllObjects];
    [_synth stopSpeakingAtBoundary:AVSpeechBoundaryImmediate];
    _synth.delegate = nil;
    _synth = nil;
    [super dispose];
}

#pragma mark - Events

- (void)sendEvent:(NSDictionary *)event keep:(BOOL)keep callbackId:(NSString *)callbackId
{
    CDVPluginResult *result = [CDVPluginResult resultWithStatus:CDVCommandStatus_OK messageAsDictionary:event];
    [result setKeepCallbackAsBool:keep];
    [self.commandDelegate sendPluginResult:result callbackId:callbackId];
}

/** @param code a SpeechSynthesisErrorEvent.error value, as the Android side sends. */
- (void)sendError:(NSString *)code callbackId:(NSString *)callbackId
{
    NSDictionary *event = @{ @"type": @"error", @"error": code, @"charIndex": @0, @"elapsedTime": @0, @"name": @"" };
    [self.commandDelegate sendPluginResult:[CDVPluginResult resultWithStatus:CDVCommandStatus_ERROR messageAsDictionary:event]
                                callbackId:callbackId];
}

/** Delegate calls may come off the main thread; _pending is used on the main thread only. */
- (void)onMain:(dispatch_block_t)block
{
    if ([NSThread isMainThread]) {
        block();
    } else {
        dispatch_async(dispatch_get_main_queue(), block);
    }
}

- (void)fire:(NSDictionary *)event forUtterance:(AVSpeechUtterance *)utterance last:(BOOL)last
{
    [self onMain:^{
        NSString *callbackId = [self->_pending objectForKey:utterance];
        if (!callbackId) {
            return;
        }
        if (last) {
            [self->_pending removeObjectForKey:utterance];
        }
        [self sendEvent:event keep:!last callbackId:callbackId];
    }];
}

- (void)speechSynthesizer:(AVSpeechSynthesizer *)synthesizer didStartSpeechUtterance:(AVSpeechUtterance *)utterance
{
    [self fire:@{ @"type": @"start", @"charIndex": @0, @"elapsedTime": @0, @"name": @"" } forUtterance:utterance last:NO];
}

- (void)speechSynthesizer:(AVSpeechSynthesizer *)synthesizer didFinishSpeechUtterance:(AVSpeechUtterance *)utterance
{
    [self fire:@{ @"type": @"end" } forUtterance:utterance last:YES];
}

- (void)speechSynthesizer:(AVSpeechSynthesizer *)synthesizer didCancelSpeechUtterance:(AVSpeechUtterance *)utterance
{
    // Stopped by someone else (an audio interruption …): an end, as WebKit reports it.
    [self fire:@{ @"type": @"end" } forUtterance:utterance last:YES];
}

- (void)speechSynthesizer:(AVSpeechSynthesizer *)synthesizer didPauseSpeechUtterance:(AVSpeechUtterance *)utterance
{
    [self fire:@{ @"type": @"pause" } forUtterance:utterance last:NO];
}

- (void)speechSynthesizer:(AVSpeechSynthesizer *)synthesizer didContinueSpeechUtterance:(AVSpeechUtterance *)utterance
{
    [self fire:@{ @"type": @"resume" } forUtterance:utterance last:NO];
}

- (void)speechSynthesizer:(AVSpeechSynthesizer *)synthesizer willSpeakRangeOfSpeechString:(NSRange)characterRange utterance:(AVSpeechUtterance *)utterance
{
    [self fire:@{ @"type": @"boundary", @"name": @"word", @"charIndex": @(characterRange.location), @"charLength": @(characterRange.length) }
  forUtterance:utterance
          last:NO];
}

@end
