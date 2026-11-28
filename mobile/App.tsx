import React, {useEffect, useMemo, useState} from 'react';
import {
  ActivityIndicator,
  FlatList,
  Image,
  NativeEventEmitter,
  NativeModules,
  PermissionsAndroid,
  Platform,
  Pressable,
  StatusBar,
  StyleSheet,
  Switch,
  Text,
  TextInput,
  View,
} from 'react-native';
import {SafeAreaProvider, SafeAreaView} from 'react-native-safe-area-context';

type InstalledApp = {packageName: string; name: string};
type FirewallState = 'STOPPED' | 'STARTING' | 'RUNNING' | 'ERROR';
type FirewallStatusEvent = {state: FirewallState; message?: string};

type FirewallNativeModule = {
  addListener: (eventName: string) => void;
  removeListeners: (count: number) => void;
  getInstalledApps: () => Promise<InstalledApp[]>;
  getSelectedApps: () => Promise<string[]>;
  saveSelectedApps: (packageNames: string[]) => Promise<boolean>;
  getStatus: () => Promise<FirewallState>;
  requestVpnAuthorization: () => Promise<boolean>;
  startFirewall: (packageNames: string[]) => Promise<boolean>;
  stopFirewall: () => Promise<boolean>;
};

const FirewallModule = NativeModules.FirewallModule as FirewallNativeModule;

function App() {
  const [showSplash, setShowSplash] = useState(true);
  const [apps, setApps] = useState<InstalledApp[]>([]);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [state, setState] = useState<FirewallState>('STOPPED');
  const [message, setMessage] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const splashTimer = setTimeout(() => setShowSplash(false), 1400);
    const events = new NativeEventEmitter(FirewallModule as any);
    const subscription = events.addListener('FirewallStatus', (...args) => {
      const event = args[0] as FirewallStatusEvent;
      setState(event.state);
      setMessage(event.message ?? '');
      setError(event.state === 'ERROR' ? event.message ?? 'The VPN service stopped.' : null);
    });

    Promise.all([FirewallModule.getInstalledApps(), FirewallModule.getStatus()])
      .then(async ([installedApps, currentState]) => {
        const installedPackages = new Set(installedApps.map(app => app.packageName));
        setApps(installedApps);
        setState(currentState);
        try {
          const savedPackages = await FirewallModule.getSelectedApps();
          setSelected(new Set(savedPackages.filter(packageName => installedPackages.has(packageName))));
        } catch (reason) {
          setError(`Could not restore saved selections: ${errorText(reason)}`);
        }
      })
      .catch((reason: unknown) => setError(errorText(reason)))
      .finally(() => setLoading(false));

    return () => {
      clearTimeout(splashTimer);
      subscription.remove();
    };
  }, []);

  const visibleApps = useMemo(() => {
    const query = search.trim().toLowerCase();
    return query
      ? apps.filter(
          app =>
            app.name.toLowerCase().includes(query) ||
            app.packageName.toLowerCase().includes(query),
        )
      : apps;
  }, [apps, search]);

  if (showSplash) {
    return (
      <View style={styles.splash}>
        <Image source={require('./assets/branding/splash-background.jpg')} resizeMode="cover" style={StyleSheet.absoluteFillObject} />
        <View style={styles.splashShade} />
        <View style={styles.splashContent}>
          <BrandMark size={92} />
          <Text style={styles.splashTitle}>Ads Firewall</Text>
          <Text style={styles.splashSubtitle}>Your apps. Your connection.</Text>
        </View>
        <Text style={styles.splashFooter}>PRIVATE · ON-DEVICE PROTECTION</Text>
      </View>
    );
  }

  const toggleSelection = (packageName: string) => {
    if (state === 'RUNNING' || state === 'STARTING' || busy) return;
    const next = new Set(selected);
    if (next.has(packageName)) next.delete(packageName);
    else next.add(packageName);
    setSelected(next);
    FirewallModule.saveSelectedApps(Array.from(next)).catch((reason: unknown) => {
      setError(`Could not save app selections: ${errorText(reason)}`);
    });
  };

  const toggleFirewall = async () => {
    if (busy || state === 'STARTING') return;
    setError(null);
    setBusy(true);
    try {
      if (state === 'RUNNING') {
        await FirewallModule.stopFirewall();
        setState('STOPPED');
        setMessage('Firewall is off.');
        return;
      }
      if (selected.size === 0) {
        setError('Choose at least one app to block first.');
        return;
      }
      if (Platform.OS === 'android' && Platform.Version >= 33) {
        await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
      }

      setState('STARTING');
      setMessage('Waiting for Android VPN authorization…');
      const authorized = await FirewallModule.requestVpnAuthorization();
      if (!authorized) {
        setState('STOPPED');
        setMessage('');
        setError('VPN permission was not granted. Allow Ads Firewall to create a VPN connection, then try again.');
        return;
      }
      setMessage('Starting the local VPN…');
      const started = await FirewallModule.startFirewall(Array.from(selected));
      if (!started) throw new Error('Android did not start the VPN service. Try again.');
    } catch (reason) {
      setState('STOPPED');
      setMessage('');
      setError(errorText(reason));
    } finally {
      setBusy(false);
    }
  };

  const header = (
    <View>
      <View style={styles.brandLine}>
        <BrandMark size={32} />
        <Text style={styles.eyebrow}>ANDROID FIREWALL · PROTOTYPE</Text>
      </View>
      <Text style={styles.title}>Choose what gets online.</Text>
      <Text style={styles.subtitle}>
        Selected apps lose network access. Other apps keep using the phone’s normal connection.
      </Text>

      <View style={styles.statusCard}>
        <View style={styles.statusLine}>
          <View style={[styles.dot, state === 'RUNNING' && styles.dotOn, state === 'ERROR' && styles.dotError]} />
          <Text style={styles.statusTitle}>
            {state === 'RUNNING' ? 'Firewall active' : state === 'STARTING' ? 'Starting firewall' : state === 'ERROR' ? 'Firewall needs attention' : 'Firewall off'}
          </Text>
          {state === 'STARTING' && <ActivityIndicator size="small" color="#b8f474" />}
        </View>
        <Text style={styles.statusText}>
          {message || (state === 'RUNNING' ? 'Selected app packets are being discarded by the local VPN.' : 'Selections apply only while the firewall is on.')}
        </Text>
        {state !== 'RUNNING' && selected.size === 0 && !error ? (
          <Text style={styles.selectionHint}>Select at least one app below before turning the firewall on.</Text>
        ) : null}
        <View style={styles.statusFooter}>
          <Text style={styles.countText}>{selected.size} {selected.size === 1 ? 'app' : 'apps'} selected</Text>
          <Pressable
            accessibilityRole="button"
            accessibilityHint={selected.size === 0 && state !== 'RUNNING' ? 'Select one or more apps below first.' : undefined}
            onPress={toggleFirewall}
            disabled={busy || state === 'STARTING'}
            style={[styles.powerButton, state === 'RUNNING' && styles.powerButtonOn, (busy || state === 'STARTING') && styles.disabled]}>
            <Text style={[styles.powerButtonText, state === 'RUNNING' && styles.powerButtonTextOn]}>
              {busy ? 'Please wait…' : state === 'RUNNING' ? 'Turn off' : state === 'STARTING' ? 'Starting…' : 'Turn on'}
            </Text>
          </Pressable>
        </View>
      </View>

      {error ? <Text style={styles.error}>{error}</Text> : null}

      <View style={styles.listHeader}>
        <View>
          <Text style={styles.sectionTitle}>Your apps</Text>
          <Text style={styles.sectionHint}>{state === 'RUNNING' ? 'Turn the firewall off to change selections.' : 'Select apps whose internet access to block.'}</Text>
        </View>
        <Text style={styles.appCount}>{apps.length}</Text>
      </View>
      <TextInput
        value={search}
        onChangeText={setSearch}
        placeholder="Search apps"
        placeholderTextColor="#81938a"
        accessibilityLabel="Search installed apps"
        style={styles.search}
        editable={state !== 'RUNNING'}
        autoCapitalize="none"
        returnKeyType="search"
      />
    </View>
  );

  return (
    <SafeAreaProvider>
      <SafeAreaView style={styles.safeArea}>
        <StatusBar barStyle="light-content" />
        <FlatList
          data={visibleApps}
          keyExtractor={item => item.packageName}
          ListHeaderComponent={header}
          ListEmptyComponent={
            <View style={styles.empty}>
              {loading ? <ActivityIndicator color="#b8f474" /> : null}
              <Text style={styles.emptyText}>{loading ? 'Loading installed apps…' : search ? 'No matching apps.' : 'No launchable apps were found.'}</Text>
            </View>
          }
          renderItem={({item}) => {
            const checked = selected.has(item.packageName);
            return (
              <View style={styles.appRow}>
                <View style={styles.appMark}><Text style={styles.appMarkText}>{item.name.slice(0, 1).toUpperCase()}</Text></View>
                <View style={styles.appCopy}>
                  <Text numberOfLines={1} style={styles.appName}>{item.name}</Text>
                  <Text numberOfLines={1} style={styles.packageName}>{item.packageName}</Text>
                </View>
                <Switch
                  value={checked}
                  onValueChange={() => toggleSelection(item.packageName)}
                  disabled={state === 'RUNNING' || state === 'STARTING' || busy}
                  trackColor={{false: '#31423a', true: '#669b36'}}
                  thumbColor={checked ? '#d7ff9d' : '#b5c0ba'}
                  accessibilityLabel={`Block internet for ${item.name}`}
                />
              </View>
            );
          }}
          contentContainerStyle={styles.content}
          keyboardShouldPersistTaps="handled"
        />
      </SafeAreaView>
    </SafeAreaProvider>
  );
}

function errorText(reason: unknown): string {
  return reason instanceof Error ? reason.message : String(reason);
}

function BrandMark({size}: {size: number}) {
  return (
    <View style={{width: size, height: size, borderRadius: size * 0.3, backgroundColor: '#b8f474', alignItems: 'center', justifyContent: 'center', borderWidth: size > 60 ? 1 : 0, borderColor: '#e0ffbe'}}>
      <Text style={{color: '#142014', fontSize: size * 0.522, fontWeight: '900', letterSpacing: size * -0.033}}>A</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  splash: {flex: 1, backgroundColor: '#101b18', alignItems: 'center', justifyContent: 'center'},
  splashShade: {...StyleSheet.absoluteFillObject, backgroundColor: 'rgba(8, 18, 15, 0.72)'},
  splashContent: {alignItems: 'center', marginTop: -12},
  splashTitle: {color: '#f3f8f4', fontSize: 29, fontWeight: '800', letterSpacing: -0.5, marginTop: 24},
  splashSubtitle: {color: '#c3d0c8', fontSize: 14, marginTop: 8},
  splashFooter: {position: 'absolute', bottom: 42, color: '#b8c8bd', fontSize: 10, fontWeight: '700', letterSpacing: 1.6},
  safeArea: {flex: 1, backgroundColor: '#101b18'},
  content: {paddingHorizontal: 20, paddingTop: 14, paddingBottom: 36},
  brandLine: {flexDirection: 'row', alignItems: 'center', gap: 10, marginBottom: 24},
  eyebrow: {color: '#a1b3a9', fontSize: 11, fontWeight: '700', letterSpacing: 1.2},
  title: {color: '#f3f8f4', fontSize: 30, fontWeight: '800', letterSpacing: -0.8},
  subtitle: {color: '#a8b7af', fontSize: 15, lineHeight: 23, marginTop: 10, marginBottom: 22},
  statusCard: {backgroundColor: '#1a2923', borderColor: '#2e4238', borderWidth: 1, borderRadius: 20, padding: 18, marginBottom: 25},
  statusLine: {flexDirection: 'row', alignItems: 'center', gap: 10},
  dot: {width: 9, height: 9, borderRadius: 5, backgroundColor: '#7c8981'},
  dotOn: {backgroundColor: '#b8f474'},
  dotError: {backgroundColor: '#ff7e71'},
  statusTitle: {flex: 1, color: '#eff6f0', fontWeight: '700', fontSize: 16},
  statusText: {color: '#a6b4ac', fontSize: 13, lineHeight: 19, marginTop: 9},
  selectionHint: {color: '#d0e7bd', fontSize: 12, lineHeight: 18, marginTop: 10},
  statusFooter: {borderTopWidth: 1, borderTopColor: '#304238', marginTop: 16, paddingTop: 14, flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center'},
  countText: {color: '#b9c9bf', fontSize: 13, fontWeight: '600'},
  powerButton: {borderRadius: 11, paddingVertical: 10, paddingHorizontal: 18, backgroundColor: '#b8f474'},
  powerButtonText: {color: '#142014', fontSize: 14, fontWeight: '800'},
  powerButtonOn: {backgroundColor: '#8e3d34'},
  powerButtonTextOn: {color: '#fff0ed'},
  disabled: {opacity: 0.42},
  error: {color: '#ffd0c7', backgroundColor: '#3d2523', borderColor: '#71443e', borderWidth: 1, borderRadius: 12, padding: 12, marginTop: -12, marginBottom: 22, fontSize: 13, lineHeight: 19},
  listHeader: {flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14},
  sectionTitle: {color: '#f1f6f2', fontSize: 20, fontWeight: '800'},
  sectionHint: {color: '#92a49a', fontSize: 12, marginTop: 5},
  appCount: {color: '#bdd4c5', backgroundColor: '#213229', paddingHorizontal: 10, paddingVertical: 5, borderRadius: 20, fontSize: 12, fontWeight: '700'},
  search: {backgroundColor: '#1a2923', borderColor: '#2e4238', borderWidth: 1, borderRadius: 12, paddingHorizontal: 14, paddingVertical: 12, color: '#eff6f0', fontSize: 14, marginBottom: 10},
  appRow: {minHeight: 72, flexDirection: 'row', alignItems: 'center', borderBottomWidth: StyleSheet.hairlineWidth, borderBottomColor: '#2c3b34', gap: 12},
  appMark: {width: 42, height: 42, borderRadius: 13, backgroundColor: '#283c31', alignItems: 'center', justifyContent: 'center'},
  appMarkText: {color: '#d8f4c0', fontWeight: '800', fontSize: 17},
  appCopy: {flex: 1, minWidth: 0},
  appName: {color: '#edf5ef', fontSize: 14, fontWeight: '700'},
  packageName: {color: '#7f9588', fontSize: 11, marginTop: 4},
  empty: {minHeight: 120, alignItems: 'center', justifyContent: 'center', gap: 10},
  emptyText: {color: '#91a49a', fontSize: 13, textAlign: 'center'},
});

export default App;
