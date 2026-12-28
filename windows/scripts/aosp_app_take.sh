# aosp_app_take.sh -- sourced, not run: which of android-all 14's classes are AOSP's app layer in
# Win.apk (docs/research/aosp-app.md). build_aosp_app.sh puts them (and what they need) into
# lib/aosp-app.jar; build_java.sh compiles the framework against them, since the framework has no
# Activity, Application, Instrumentation, LoadedApk, ActivityThread or framework Fragment of its own,
# so that both agree on one list.
#
# The lifecycle and what drives it in the app's process. A nested class goes with its outer one, but
# for ActivityManager's TaskDescription (AOSP's Activity builds one from its theme; Win.apk's
# ActivityManager lacks its setters), taken alone: Win.apk's ActivityManager stays. ToolbarActionBar
# is Activity's setActionBar(Toolbar): without it the verifier cannot check Activity, and the
# framework's class-data sharing archive leaves Activity out.
#
# Then platform classes apps extend or implement that Win.apk has no class of (PLATFORM_TAKE below):
# R8 puts a stand-in for each such class into an app built for an older minSdk, a class whose static
# initializer throws NoClassDefFoundError; on a device the boot class path's class wins over it, so
# here the platform's must exist too, or the app's stand-in is loaded and its first subclass dies.
# Google Play services' slice providers (android.app.slice.SliceProvider) were the first: it crashed
# at every start installing them. A nested class of one of Win.apk's own (NsdManager's
# ServiceInfoCallback, WifiManager's LocalOnlyHotspotCallback) is declared in Win.apk's class instead.
#
# Then what a manifest is read into (PARSED_TAKE below): IntentFilter, ComponentName, PatternMatcher,
# Signature and the activity, service, provider and permission records. Win.apk's own named no host
# class and the rest of the framework uses nothing of them AOSP's lack; AOSP's manifest parser needs
# members Win.apk's had not (docs/research/core-compat.md, section 6).
#
# And AOSP's manifest parser itself (PARSER_TAKE below): ParsingPackageUtils, what it parses into
# (the parsed components, PackageImpl) and the few classes of the package manager those name. They
# are the system server's on a device; here they run in the app's process, as the package service
# does (docs/research/core-compat.md, section 6). With them PackageInfoUtils, which makes the
# records PackageManager hands out from a parse: a permission's and a permission group's so far
# (they need no state of the package; the others do).
#
#   aosp_app_take <android-all's entry list>    prints the class files to take, one per line

# android.app.slice: the slice provider and its manager (an in-process ISliceManager answers it,
# windows/java/aosp_app SliceService). android.app.appsearch, android.net.wifi.aware and .rtt: whole
# packages, as on a device; their managers are not handed out (getSystemService answers null).
# MediaRoute2ProviderService: a media route provider's service, with the AIDL it is bound through.
# android.safetycenter: the whole package (Google Play reports to it), with the two helpers of its
# module its builders call (jarjar's Preconditions and SdkLevel); its manager is handed out over an
# in-process ISafetyCenterManager with Safety Center off (windows/java/aosp_app SafetyCenterService).
# android.content.om: the whole package, with no manager handed out (AOSP's DocumentsUI names it).
# android.speech.tts: the whole package, TextToSpeech with the engine's side of it (TextToSpeechService);
# Windows' voices are the engine (com.macapk.loader.HostSpeechService).
# ShortcutManager and ShortcutInfo, over an in-process IShortcutService (windows/java/aosp_app ShortcutService).
# MimeIconUtils: ContentResolver.getTypeInfo's icons and labels, from framework-res.
# Rational, SpannableString, SpannedString, MimeTypeMap and libcore's MimeMap with the factory of the
# platform's types: no apps extend them, but AOSP's need nothing of Win.apk's (build_aosp_app.sh adds the
# lists the factory reads, res/*.mime.types).
PLATFORM_TAKE='android/app/slice/.*|android/app/appsearch/.*|android/net/wifi/(aware|rtt)/.*|android/safetycenter/.*|android/content/om/.*|android/speech/tts/.*'
PLATFORM_TAKE+='|com/android/internal/util/MimeIconUtils|android/util/Rational|android/text/(SpannableString|SpannableStringInternal|SpannedString)|android/webkit/MimeTypeMap'
PLATFORM_TAKE+='|android/content/pm/(ShortcutManager|ShortcutInfo|AppSearchShortcut(Info|Person)|IShortcutService|Capability|CapabilityParams)([$].*)?'
PLATFORM_TAKE+='|android/content/type/DefaultMimeMapFactory|libcore/content/type/MimeMap([$].*)?'
PLATFORM_TAKE+='|android/permission/jarjar/com/android/(internal/util/Preconditions|modules/utils/build/SdkLevel)'
PLATFORM_TAKE+='|android/media/(MediaRoute2ProviderService|MediaRoute2ProviderInfo|IMediaRoute2ProviderService'
PLATFORM_TAKE+='|IMediaRoute2ProviderServiceCallback)([$].*)?'

# DATA_TAKE: classes that hold or format data and reach nothing of the host, which Win.apk had written
# again with members missing (docs/research/core-compat.md, section 5): org.json, whose tokener lacked
# eight public methods; the media, Bluetooth, MIDI and job records; ErrnoException, whose
# message lacked the error's name; and what they name. libcore's Os with its wrappers, whole, for that
# message (Libcore.os.strerror): the graphics' and resources' closures each take a part of it, and which
# part depends on what the framework lacks. Its Linux is Win.apk's (windows/java/aosp_res).
DATA_TAKE='org/json/.*|android/media/(ExifInterface|ExifInterfaceUtils|AudioFormat|MediaFormat|MediaDescription)|android/media/midi/MidiDeviceInfo'
DATA_TAKE+='|android/bluetooth/BluetoothClass|android/bluetooth/le/(ScanRecord|BluetoothLeUtils|TransportDiscoveryData|TransportBlock)'
DATA_TAKE+='|android/system/ErrnoException|android/net/MacAddress|android/net/connectivity/com/android/net/module/util/MacAddressUtils'
DATA_TAKE+='|android/app/job/JobWorkItem|android/text/BidiFormatter'
DATA_TAKE+='|libcore/io/(Libcore|Os|ForwardingOs|BlockGuardOs)|dalvik/system/SocketTagger'
# The contracts of the contacts, calendar and call log providers; the records of networks, Wi-Fi, LE
# advertising and scanning, playback metrics and lights.
DATA_TAKE+='|android/provider/(CalendarContract|ContactsContract|ContactsInternal|CallLog)|android/content/CursorEntityIterator|com/google/android/collect/Sets'
DATA_TAKE+='|android/net/(IpConfiguration|LinkAddress|LinkProperties|RouteInfo|IpPrefix|StaticIpConfiguration|DhcpInfo|IpSecAlgorithm|UrlQuerySanitizer|NetworkUtils|CaptivePortalData)'
DATA_TAKE+='|android/net/connectivity/com/android/(modules/utils/build/SdkLevel|net/module/util/(CollectionUtils|LinkPropertiesUtils|NetUtils|NetworkStackConstants|InetAddressUtils|Inet4AddressUtils))'
DATA_TAKE+='|android/net/wifi/(ScanResult|AnqpInformationElement|MloLink|SecurityParams|WifiConfiguration|WifiInfo|WpsInfo|WifiSsid|SupplicantState|WifiEnterpriseConfig|WifiNetworkSpecifier|WifiNetworkSuggestion|ParcelUtil|util/(HexEncoding|ScanResultUtil))|android/net/wifi/p2p/(WifiP2pConfig|WifiP2pDevice|WifiP2pWfdInfo)'
DATA_TAKE+='|com/android/wifi/x/com/android/(modules/utils/build/SdkLevel|net/module/util/(MacAddressUtils|Inet4AddressUtils))'
DATA_TAKE+='|android/bluetooth/Attributable|android/bluetooth/le/(AdvertiseData|AdvertiseSettings|AdvertisingSetParameters|ScanSettings|ScanFilter|ScanResult|TransportBlockFilter)'
DATA_TAKE+='|android/media/(ApplicationMediaCapabilities|MediaFeature|AudioProfile)|android/media/metrics/(Event|NetworkEvent|TrackChangeEvent|PlaybackErrorEvent|PlaybackStateEvent)'
DATA_TAKE+='|android/hardware/lights/Light|android/telephony/AccessNetworkConstants|android/content/pm/PackageStats|android/service/autofill/InlinePresentation'
# What android.system.Os takes and gives that Win.apk had none of (its Os lacked the calls).
DATA_TAKE+='|android/system/(GaiException|Int32Ref|StructAddrinfo|StructCapUserData|StructCapUserHeader|StructGroupReq|StructIfaddrs|StructLinger|StructPasswd|StructRlimit|StructUcred|UnixSocketAddress|NetlinkSocketAddress|PacketSocketAddress)'

# Requests, capabilities and states of networks; jobs, notification channels, associations, media records.
DATA_TAKE+='|android/net/(CaptivePortal|ICaptivePortal|NetworkCapabilities|NetworkRequest|NetworkInfo|NetworkSpecifier|StringNetworkSpecifier|MatchAllNetworkSpecifier|TransportInfo|VpnProfileState|ParseException|TestNetworkSpecifier)|android/net/nsd/NsdServiceInfo'
DATA_TAKE+='|android/net/connectivity/com/android/net/module/util/(BitUtils|NetworkCapabilitiesUtils|NetworkIdentityUtils)|com/android/internal/telephony/util/TelephonyUtils'
DATA_TAKE+='|android/os/WorkSource|android/location/Location|android/app/job/JobInfo|android/app/(NotificationChannel|NotificationChannelGroup|WallpaperColors)|com/android/internal/graphics/palette/[^/$]*|com/android/internal/ml/clustering/KMeans'
DATA_TAKE+='|android/media/(RouteDiscoveryPreference|MediaSyncEvent|MediaTimestamp|DrmInitData|MediaMetadata)|android/media/metrics/PlaybackMetrics'
DATA_TAKE+='|android/companion/(BluetoothLeDeviceFilter|BluetoothDeviceFilter|WifiDeviceFilter|AssociationRequest|AssociationInfo|AssociatedDevice)|android/companion/BluetoothDeviceFilterUtils|android/provider/OneTimeUseBuilder'
DATA_TAKE+='|android/app/admin/(SystemUpdateInfo|PreferentialNetworkServiceConfig|ManagedSubscriptionsPolicy)|android/content/pm/(ModuleInfo|verify/domain/DomainVerificationUserState)'
DATA_TAKE+='|android/sax/[^/$]*|android/service/voice/VisibleActivityInfo|android/telephony/mbms/ServiceInfo|android/telephony/PreciseDataConnectionState'
# Text spans, credentials, autofill, and more records that hold data.
DATA_TAKE+='|android/location/LocationListener'
DATA_TAKE+='|android/credentials/(GetCredentialResponse|ClearCredentialStateRequest|CreateCredentialResponse|Credential|CreateCredentialRequest|GetCredentialRequest|CredentialOption)'
DATA_TAKE+='|android/service/credentials/(ClearCredentialStateRequest|BeginGetCredentialOption|CallingAppInfo)'
DATA_TAKE+='|android/service/autofill/(FieldClassification|FillContext|FillRequest|CharSequenceTransformation|BatchUpdates|ImageTransformation)'
DATA_TAKE+='|android/media/(AudioTimestamp|AudioRecordingConfiguration|Rating|session/PlaybackState)'
DATA_TAKE+='|android/telephony/(CellInfo|TelephonyDisplayInfo|euicc/DownloadableSubscription)'
DATA_TAKE+='|android/telecom/PhoneAccountHandle'
DATA_TAKE+='|android/os/storage/StorageVolume'
DATA_TAKE+='|android/content/pm/(ApkChecksum|ConfigurationInfo|PackageInfo)'
DATA_TAKE+='|android/content/Loader'
DATA_TAKE+='|android/hardware/camera2/params/(MeteringRectangle|SessionConfiguration)'
DATA_TAKE+='|android/system/StructStat'
DATA_TAKE+='|android/service/notification/ZenPolicy'
DATA_TAKE+='|android/app/admin/(FreezePeriod|FactoryResetProtectionPolicy|SystemUpdatePolicy)'
DATA_TAKE+='|android/app/(AsyncNotedAppOp|WallpaperInfo|RemoteAction|Person|AutomaticZenRule)'
DATA_TAKE+='|android/accessibilityservice/AccessibilityServiceInfo'
DATA_TAKE+='|android/appwidget/AppWidgetProviderInfo'
DATA_TAKE+='|android/text/(SpannableStringBuilder|GraphicsOperations)'
DATA_TAKE+='|android/util/AtomicFile'
DATA_TAKE+='|android/companion/virtual/VirtualDevice'
DATA_TAKE+='|android/text/style/[A-Za-z]*'

# What else of the SDK (API 34) Win.apk had no class of, with what those name: found by comparing the
# staged jars with the SDK's android.jar (docs/research/core-compat.md, section 5, which lists the
# packages still absent). No service of theirs is running: their managers are not handed out.
SDK_TAKE='android/app/(MediaRouteActionProvider|MediaRouteButton|StatusBarManager|ZygotePreload)'
SDK_TAKE+='|android/app/admin/(ConnectEvent|DeviceAdminInfo|DevicePolicyIdentifiers|DevicePolicyResources)'
SDK_TAKE+='|android/app/admin/(DnsEvent|PolicyUpdateReceiver|PolicyUpdateResult|TargetUser)'
SDK_TAKE+='|android/app/admin/(UnsafeStateException)'
SDK_TAKE+='|android/app/blob/(BlobHandle|BlobInfo|BlobStoreManager|IBlobCommitCallback|IBlobStoreManager)'
SDK_TAKE+='|android/app/blob/(IBlobStoreSession|LeaseInfo)'
SDK_TAKE+='|android/app/people/(ConversationChannel|ConversationStatus|IConversationListener|IPeopleManager|PeopleManager)'
SDK_TAKE+='|android/bluetooth/(BluetoothCsipSetCoordinator|BluetoothLeAudio|BluetoothLeAudioCodecConfig)'
SDK_TAKE+='|android/bluetooth/(BluetoothLeAudioCodecConfigMetadata|BluetoothLeAudioCodecStatus)'
SDK_TAKE+='|android/bluetooth/(BluetoothLeAudioContentMetadata|BluetoothLeBroadcastChannel)'
SDK_TAKE+='|android/bluetooth/(BluetoothLeBroadcastMetadata|BluetoothLeBroadcastSettings)'
SDK_TAKE+='|android/bluetooth/(BluetoothLeBroadcastSubgroup|BluetoothLeBroadcastSubgroupSettings)'
SDK_TAKE+='|android/bluetooth/(BluetoothProfileConnector|BluetoothSocketException|BluetoothStatusCodes)'
SDK_TAKE+='|android/bluetooth/(BluetoothUtils|IBluetoothCsipSetCoordinator)'
SDK_TAKE+='|android/bluetooth/(IBluetoothCsipSetCoordinatorLockCallback|IBluetoothLeAudio)'
SDK_TAKE+='|android/bluetooth/(IBluetoothLeAudioCallback|IBluetoothLeBroadcastCallback)'
SDK_TAKE+='|android/bluetooth/(IBluetoothProfileServiceConnection|IBluetoothStateChangeCallback)'
SDK_TAKE+='|android/devicelock/(DeviceId|DeviceLockManager|IDeviceLockService|IGetDeviceIdCallback)'
SDK_TAKE+='|android/devicelock/(IGetKioskAppsCallback|IIsDeviceLockedCallback|ILockUnlockDeviceCallback)'
SDK_TAKE+='|android/hardware/biometrics/(IBiometricContextListener|IBiometricSysuiReceiver|PromptInfo)'
SDK_TAKE+='|android/hardware/fingerprint/IUdfpsRefreshRateRequestCallback'
SDK_TAKE+='|android/hardware/hdmi/(DeviceFeatures|HdmiDeviceInfo)'
SDK_TAKE+='|android/media/(BaseMediaParceledListSlice|Controller2Link|IMediaCommunicationService)'
SDK_TAKE+='|android/media/(IMediaCommunicationServiceCallback|IMediaController2|IMediaSession2)'
SDK_TAKE+='|android/media/(IMediaSession2Service|INearbyMediaDevicesProvider)'
SDK_TAKE+='|android/media/(INearbyMediaDevicesUpdateCallback|MediaCommunicationManager|MediaController2)'
SDK_TAKE+='|android/media/(MediaParceledListSlice|MediaServiceManager|MediaSession2|MediaSession2Service)'
SDK_TAKE+='|android/media/(NearbyDevice|NearbyMediaDevicesProvider|Session2Command|Session2CommandGroup)'
SDK_TAKE+='|android/media/(Session2Link)|android/media/internal/annotation/MinSdk'
SDK_TAKE+='|android/media/tv/(AdBuffer|AdRequest|AdResponse|AitInfo|BroadcastInfoRequest)'
SDK_TAKE+='|android/media/tv/(BroadcastInfoResponse|CommandRequest|CommandResponse|DsmccRequest)'
SDK_TAKE+='|android/media/tv/(DsmccResponse|ITvInputService|ITvInputServiceCallback|ITvInputSession)'
SDK_TAKE+='|android/media/tv/(ITvInputSessionCallback|PesRequest|PesResponse|SectionRequest|SectionResponse)'
SDK_TAKE+='|android/media/tv/(StreamEventRequest|StreamEventResponse|TableRequest|TableResponse)'
SDK_TAKE+='|android/media/tv/(TimelineRequest|TimelineResponse|TsRequest|TsResponse|TvInputHardwareInfo)'
SDK_TAKE+='|android/media/tv/(TvInputService|TvRecordingClient|TvRecordingInfo|TvTrackInfo|TvView)'
SDK_TAKE+='|android/media/tv/interactive/(AppLinkInfo|ITvInteractiveAppClient|ITvInteractiveAppManager)'
SDK_TAKE+='|android/media/tv/interactive/(ITvInteractiveAppManagerCallback|ITvInteractiveAppService)'
SDK_TAKE+='|android/media/tv/interactive/(ITvInteractiveAppServiceCallback|ITvInteractiveAppSession)'
SDK_TAKE+='|android/media/tv/interactive/(ITvInteractiveAppSessionCallback|TvInteractiveAppManager)'
SDK_TAKE+='|android/media/tv/interactive/(TvInteractiveAppService|TvInteractiveAppServiceInfo)'
SDK_TAKE+='|android/media/tv/interactive/(TvInteractiveAppView)'
SDK_TAKE+='|android/mtp/(MtpConstants|MtpDevice|MtpDeviceInfo|MtpEvent|MtpObjectInfo|MtpStorageInfo)'
SDK_TAKE+='|android/net/(ConnectivityDiagnosticsManager|DscpPolicy|EthernetNetworkSpecifier)'
SDK_TAKE+='|android/net/(IConnectivityDiagnosticsCallback|IConnectivityManager|INetworkAgent)'
SDK_TAKE+='|android/net/(INetworkAgentRegistry|InvalidPacketException|IpSecConfig|IpSecTransform)'
SDK_TAKE+='|android/net/(KeepalivePacketData|NattKeepalivePacketData|NetworkAgentConfig|NetworkScore)'
SDK_TAKE+='|android/net/(NetworkState|NetworkStateSnapshot|OemNetworkPreferences|ProfileNetworkPreference)'
SDK_TAKE+='|android/net/(QosFilter|QosSession|QosSessionAttributes|QosSocketInfo|TcpKeepalivePacketData)'
SDK_TAKE+='|android/net/(TelephonyNetworkSpecifier|UidRange)'
SDK_TAKE+='|android/net/connectivity/android/net/(ConnectionInfo|INetworkActivityListener)'
SDK_TAKE+='|android/net/connectivity/android/net/(INetworkOfferCallback|IOnCompleteListener|IQosCallback)'
SDK_TAKE+='|android/net/connectivity/android/net/(ISocketKeepaliveCallback|QosFilterParcelable)'
SDK_TAKE+=''
SDK_TAKE+='|android/net/wifi/(EasyConnectStatusCallback|SoftApConfiguration|WifiAvailableChannel)'
SDK_TAKE+='|android/net/wifi/hotspot2/(ConfigParser|PasspointConfiguration)'
SDK_TAKE+='|android/net/wifi/hotspot2/omadm/(PpsMoParser|XMLNode)'
SDK_TAKE+='|android/net/wifi/hotspot2/pps/(Credential|HomeSp|Policy|UpdateParameter)'
SDK_TAKE+='|android/net/wifi/p2p/nsd/(WifiP2pUpnpServiceInfo|WifiP2pUpnpServiceRequest)'
SDK_TAKE+='|android/nfc/(AvailableNfcAntenna|NfcAntennaInfo)|android/opengl/(GLES10Ext|GLES11Ext)'
SDK_TAKE+='|android/provider/(CloudMediaProvider|CloudMediaProviderContract|IAsyncContentProvider)'
SDK_TAKE+='|android/provider/(ICloudMediaSurfaceController|ICloudMediaSurfaceStateChangedCallback)'
SDK_TAKE+='|android/provider/(SettingsSlicesContract|SimPhonebookContract)'
SDK_TAKE+='|android/telecom/(CallRedirectionService|PhoneAccountSuggestion)'
SDK_TAKE+='|android/telephony/data/(EpsBearerQosSessionAttributes|NrQosSessionAttributes)'
SDK_TAKE+='|com/android/bluetooth/x/com/android/modules/utils/(ISynchronousResultReceiver|SynchronousResultReceiver)'
SDK_TAKE+='|com/android/internal/logging/InstanceId'
SDK_TAKE+='|com/android/internal/statusbar/(IAddTileResultCallback|ISessionListener|IStatusBar)'
SDK_TAKE+='|com/android/internal/statusbar/(IStatusBarService|IUndoMediaTransferCallback|LetterboxDetails)'
SDK_TAKE+='|com/android/internal/statusbar/(NotificationVisibility|RegisterStatusBarResult|StatusBarIcon)'
SDK_TAKE+='|com/android/internal/telecom/(ICallRedirectionAdapter|ICallRedirectionService)'
SDK_TAKE+='|android/media/(Session2Token|internal/utils/build/SdkLevel)|android/bluetooth/BluetoothProfile[$]ForwardingServiceListener'
SDK_TAKE+='|android/media/tv/(DvbDeviceInfo|ITvInputClient|ITvInputHardware|ITvInputHardwareCallback|ITvInputManager|ITvInputManagerCallback)'
SDK_TAKE+='|android/media/tv/(ITvInputSessionWrapper|TunedInfo|TvContentRatingSystemInfo|TvInputInfo|TvInputManager|TvStreamConfig)'
SDK_TAKE+='|android/media/tv/interactive/ITvInteractiveAppSessionWrapper|android/net/IpSecTransformResponse|android/net/wifi/hotspot2/omadm/XMLParser'
SDK_TAKE+='|android/net/connectivity/(android/net/QosSocketFilter|com/android/net/module/util/IpUtils)|com/android/wifi/x/com/android/internal/util/Preconditions'
SDK_TAKE+='|android/app/Notification[$](WearableExtender|CarExtender|Action[$](Extender|WearableExtender))'

# What the parser, the package records and the permission check below them name.
SDK_TAKE+='|android/content/pm/(SigningDetails|VerifierInfo|DataLoaderParams|DataLoaderParamsParcel|IDataLoaderStatusListener|IPackageLoadingProgressCallback)'
SDK_TAKE+='|android/os/incremental/(I[A-Za-z0-9]*|PerUidReadTimeouts|StorageHealthCheckParams|V4Signature)|android/util/PackageUtils|com/android/internal/util/Parcelling'
SDK_TAKE+='|android/permission/(IPermissionChecker|PermissionCheckerManager)|android/compat/Compatibility|com/android/internal/compat/[A-Za-z]*'
SDK_TAKE+='|android/internal/modules/utils/build/(SdkLevel|UnboundedSdkLevel)|libcore/io/(AsynchronousCloseMonitor|IoBridge|Streams)|libcore/util/ArrayUtils'

PARSED_TAKE='android/os/PatternMatcher|android/content/(IntentFilter|ComponentName)'
PARSED_TAKE+='|android/content/pm/(PermissionInfo|PermissionGroupInfo|Signature|ActivityInfo|ServiceInfo|ProviderInfo|ApplicationInfo)'

PARSER_TAKE='com/android/server/pm/(pkg/component|pkg/parsing|parsing/pkg|split)/[^/]*'
PARSER_TAKE+='|com/android/server/pm/(SharedUidMigration|permission/CompatibilityPermissionInfo|parsing/(PackageInfoUtils|ParsedComponentStateUtils))([$].*)?'
PARSER_TAKE+='|com/android/server/pm/pkg/(AndroidPackage|AndroidPackageSplit|AndroidPackageSplitImpl|PackageState(|Internal)|PackageUserState(|Internal|Default|Utils))([$].*)?'
PARSER_TAKE+='|android/app/AppDetailsActivity|android/content/pm/PackageParser[$](Callback|PackageParserException)'
PARSER_TAKE+='|com/android/internal/util/SizedInputStream|android/permission/PermissionManager[$]SplitPermissionInfo'
PARSER_TAKE+='|android/annotation/StringRes'
PARSER_TAKE+='|android/content/pm/parsing/[^/]*|android/content/pm/parsing/result/[^/]*'

aosp_app_take() {
    grep -E '^(com/android/internal/app/ToolbarActionBar([$].*)?|android/content/BroadcastReceiver([$].*)?|android/content/(ContentProviderNative|ContentProviderProxy|IContentProvider|IIntentSender|IIntentReceiver)([$].*)?|android/os/(ICancellationSignal|RemoteCallback|IRemoteCallback)([$].*)?|android/app/servertransaction/.*|android/app/ActivityManager[$]TaskDescription([$].*)?|android/app/(ActionBar|ActivityThread|ActivityThreadInternal|ClientTransactionHandler|ConfigurationController|Activity|ActivityClient|ActivityTaskManager|Instrumentation|ContextImpl|ReceiverRestrictedContext|LoadedApk|Application|ResourcesManager|IActivityManager|IActivityTaskManager|IActivityClientController|IApplicationThread|IAppTask|IServiceConnection|IIntentReceiver|IInstrumentationWatcher|IUiAutomationConnection|ProfilerInfo|ResultInfo|ActivityTransitionState|ActivityTransitionCoordinator|EnterTransitionCoordinator|ExitTransitionCoordinator|SharedElementCallback|Fragment|FragmentController|FragmentHostCallback|FragmentContainer|FragmentManager|FragmentManagerImpl|FragmentManagerState|FragmentManagerNonConfig|FragmentState|FragmentTransaction|FragmentTransition|FragmentBreadCrumbs|BackStackRecord|BackStackState|LoaderManager|LoaderManagerImpl|DialogFragment|ListFragment|ListActivity|ExpandableListActivity|AliasActivity|LauncherActivity|ActivityGroup|LocalActivityManager|TabActivity|ActivityOptions|ComponentOptions|Service|IntentService|ServiceStartArgs|TaskStackBuilder|VoiceInteractor|DirectAction|PictureInPictureParams|PictureInPictureUiState)([$].*)?)\.class$' \
        "$1"
    grep -E "^($PLATFORM_TAKE)\\.class\$" "$1"
    grep -E "^($PARSED_TAKE)([$].*)?\\.class\$" "$1"
    grep -E "^($DATA_TAKE)([$].*)?\\.class\$" "$1"
    grep -E "^($SDK_TAKE)([$].*)?\\.class\$" "$1"
    grep -E "^($PARSER_TAKE)\\.class\$" "$1"
}
