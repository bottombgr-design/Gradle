// Package xray runs one Xray-core instance behind the same packet interface as the WireGuard
// engine. Xray's TUN inbound reads and writes IP packets on a file descriptor; here that
// descriptor is one end of a datagram socketpair, so the app keeps ownership of the real system
// tunnel and the dispatcher stays the only thing that touches it (DECISIONS.md D-016, D-023).
package xray

import (
	"bytes"
	"encoding/json"
	"fmt"
	"net"
	"strings"
)

// MaxConfigBytes bounds the configuration the engine will parse.
const MaxConfigBytes = 1 << 20

// ConfigError says what was refused. It names keys and rules, never values, so it is safe to log.
type ConfigError struct{ Reason string }

func (e *ConfigError) Error() string { return "the Xray configuration was refused: " + e.Reason }

func refuse(format string, args ...any) error {
	return &ConfigError{Reason: fmt.Sprintf(format, args...)}
}

// Only these top-level sections may appear. Everything else (api, metrics, stats, observatory,
// reverse, fakedns, commander services) either opens a listener or exposes control surfaces.
var allowedSections = map[string]bool{
	"inbounds": true, "outbounds": true, "routing": true, "dns": true, "policy": true, "log": true,
}

// Keys that read files or point at them. The engine ships no asset files and never reads paths
// that came from a profile.
var forbiddenKeys = map[string]bool{
	"certificateFile": true, "keyFile": true, "certificate_file": true, "key_file": true,
	"fileName": true, "path_to_file": true,
	// Certificate checks are never switched off, whatever the value says.
	"allowInsecure": true, "allowInsecureCiphers": true,
}

// Value prefixes that load asset files (geoip.dat, geosite.dat, external lists).
var forbiddenPrefixes = []string{"ext:", "ext-ip:", "ext-domain:", "geoip:", "geosite:"}

// Sanitize validates an Xray JSON configuration and returns the one the engine will run.
//
// This is a second line of defence. Imported text is never passed to Xray; the app builds the
// configuration from a typed model, and this refuses anything that model could not have produced:
//   - exactly one inbound, of protocol "tun", and no other listener of any kind;
//   - no file or asset references;
//   - no direct outbound (freedom) unless it redirects every connection to a loopback address,
//     because traffic assigned to this engine must not silently leave by another path;
//   - logging forced off, so neither addresses nor identities reach the system log.
func Sanitize(raw []byte, mtu int) ([]byte, error) {
	if len(raw) == 0 || len(raw) > MaxConfigBytes {
		return nil, refuse("the size must be between 1 byte and %d bytes", MaxConfigBytes)
	}
	if mtu < 1280 || mtu > 1500 {
		return nil, refuse("the MTU must be between 1280 and 1500")
	}
	dec := json.NewDecoder(bytes.NewReader(raw))
	dec.UseNumber()
	var top map[string]json.RawMessage
	if err := dec.Decode(&top); err != nil {
		return nil, refuse("it is not a JSON object")
	}
	if dec.More() {
		return nil, refuse("trailing data after the JSON object")
	}
	for key := range top {
		if !allowedSections[key] {
			return nil, refuse("the section %q is not allowed", key)
		}
	}
	var generic any
	if err := json.Unmarshal(raw, &generic); err != nil {
		return nil, refuse("it is not valid JSON")
	}
	if err := walk(generic, 0); err != nil {
		return nil, err
	}

	var inbounds []map[string]json.RawMessage
	if err := json.Unmarshal(top["inbounds"], &inbounds); err != nil || len(inbounds) != 1 {
		return nil, refuse("exactly one inbound is required")
	}
	if protocol(inbounds[0]) != "tun" {
		return nil, refuse("the only allowed inbound protocol is \"tun\"")
	}
	var outbounds []map[string]json.RawMessage
	if err := json.Unmarshal(top["outbounds"], &outbounds); err != nil || len(outbounds) == 0 {
		return nil, refuse("at least one outbound is required")
	}
	for _, ob := range outbounds {
		if err := checkOutbound(ob); err != nil {
			return nil, err
		}
	}

	settings, _ := json.Marshal(map[string]any{"name": "np0", "MTU": mtu})
	inbounds[0]["settings"] = settings
	delete(inbounds[0], "port")
	delete(inbounds[0], "listen")
	top["inbounds"], _ = json.Marshal(inbounds)
	top["log"] = json.RawMessage(`{"loglevel":"none"}`)
	return json.Marshal(top)
}

func protocol(m map[string]json.RawMessage) string {
	var p string
	_ = json.Unmarshal(m["protocol"], &p)
	return strings.ToLower(p)
}

func checkOutbound(ob map[string]json.RawMessage) error {
	switch protocol(ob) {
	case "loopback":
		return refuse("the outbound protocol \"loopback\" is not allowed")
	case "freedom":
		var s struct {
			Redirect string `json:"redirect"`
		}
		_ = json.Unmarshal(ob["settings"], &s)
		host, _, err := net.SplitHostPort(s.Redirect)
		if err != nil || !isLoopback(host) {
			return refuse("a direct outbound is only allowed when it redirects to a loopback address")
		}
	}
	return nil
}

func isLoopback(host string) bool {
	if strings.EqualFold(host, "localhost") {
		return true
	}
	ip := net.ParseIP(host)
	return ip != nil && ip.IsLoopback()
}

const maxDepth = 32

func walk(v any, depth int) error {
	if depth > maxDepth {
		return refuse("the nesting is too deep")
	}
	switch t := v.(type) {
	case map[string]any:
		for k, child := range t {
			if forbiddenKeys[k] {
				return refuse("the key %q is not allowed", k)
			}
			if err := walk(child, depth+1); err != nil {
				return err
			}
		}
	case []any:
		for _, child := range t {
			if err := walk(child, depth+1); err != nil {
				return err
			}
		}
	case string:
		lower := strings.ToLower(t)
		for _, p := range forbiddenPrefixes {
			if strings.HasPrefix(lower, p) {
				return refuse("values that load asset files (%q) are not allowed", p)
			}
		}
	}
	return nil
}

// secretsOf returns every string value in the configuration that is long enough to be an
// identifier, key or address. Messages that come back from Xray are scrubbed of these before they
// leave the package, because Xray quotes parts of the configuration in its errors.
func secretsOf(raw []byte) []string {
	var generic any
	if json.Unmarshal(raw, &generic) != nil {
		return nil
	}
	var out []string
	var visit func(any)
	visit = func(v any) {
		switch t := v.(type) {
		case map[string]any:
			for _, c := range t {
				visit(c)
			}
		case []any:
			for _, c := range t {
				visit(c)
			}
		case string:
			if len(t) >= 6 {
				out = append(out, t)
			}
		}
	}
	visit(generic)
	return out
}

// Redact replaces every secret in message and bounds its length.
func Redact(message string, secrets []string) string {
	for _, s := range secrets {
		if s != "" {
			message = strings.ReplaceAll(message, s, "[redacted]")
		}
	}
	message = strings.NewReplacer("\n", " ", "\r", " ").Replace(message)
	if len(message) > 300 {
		message = message[:300]
	}
	return message
}
