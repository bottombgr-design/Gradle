package xray

import (
	"encoding/json"
	"strings"
	"testing"
)

const goodConfig = `{
  "inbounds": [{"protocol": "tun", "port": 0, "settings": {"name": "x", "MTU": 9000}}],
  "outbounds": [{"protocol": "freedom", "settings": {"redirect": "127.0.0.1:9"}}]
}`

func TestSanitizeAcceptsATunInboundAndForcesSettings(t *testing.T) {
	out, err := Sanitize([]byte(goodConfig), 1400)
	if err != nil {
		t.Fatal(err)
	}
	var cfg struct {
		Log      map[string]string            `json:"log"`
		Inbounds []map[string]json.RawMessage `json:"inbounds"`
	}
	if err := json.Unmarshal(out, &cfg); err != nil {
		t.Fatal(err)
	}
	if cfg.Log["loglevel"] != "none" {
		t.Fatalf("logging must be forced off, got %v", cfg.Log)
	}
	if string(cfg.Inbounds[0]["settings"]) != `{"MTU":1400,"name":"np0"}` {
		t.Fatalf("settings were not forced: %s", cfg.Inbounds[0]["settings"])
	}
	if _, ok := cfg.Inbounds[0]["port"]; ok {
		t.Fatal("the port must be removed")
	}
}

func TestSanitizeRefusals(t *testing.T) {
	cases := map[string]string{
		"extra section":       `{"api":{},"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"blackhole"}]}`,
		"metrics":             `{"metrics":{},"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"blackhole"}]}`,
		"socks inbound":       `{"inbounds":[{"protocol":"socks","port":1080}],"outbounds":[{"protocol":"blackhole"}]}`,
		"two inbounds":        `{"inbounds":[{"protocol":"tun"},{"protocol":"tun"}],"outbounds":[{"protocol":"blackhole"}]}`,
		"no inbound":          `{"outbounds":[{"protocol":"blackhole"}]}`,
		"no outbound":         `{"inbounds":[{"protocol":"tun"}]}`,
		"direct to internet":  `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"freedom"}]}`,
		"direct redirect out": `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"freedom","settings":{"redirect":"203.0.113.1:80"}}]}`,
		"loopback outbound":   `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"loopback"}]}`,
		"certificate file":    `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"blackhole","streamSettings":{"tlsSettings":{"certificates":[{"certificateFile":"/x"}]}}}]}`,
		"allow insecure":      `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"vless","streamSettings":{"security":"tls","tlsSettings":{"allowInsecure":false}}}]}`,
		"geoip asset":         `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"blackhole"}],"routing":{"rules":[{"ip":["geoip:private"],"outboundTag":"b"}]}}`,
		"ext asset":           `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"blackhole"}],"routing":{"rules":[{"domain":["ext:a.dat:b"],"outboundTag":"b"}]}}`,
		"not json":            `inbounds`,
		"trailing data":       goodConfig + `{}`,
		"array":               `[]`,
	}
	for name, cfg := range cases {
		if _, err := Sanitize([]byte(cfg), 1400); err == nil {
			t.Errorf("%s: must be refused", name)
		} else if _, ok := err.(*ConfigError); !ok {
			t.Errorf("%s: wrong error type %T", name, err)
		}
	}
}

func TestSanitizeLimits(t *testing.T) {
	if _, err := Sanitize(nil, 1400); err == nil {
		t.Error("empty must be refused")
	}
	if _, err := Sanitize([]byte(strings.Repeat(" ", MaxConfigBytes+1)), 1400); err == nil {
		t.Error("oversized must be refused")
	}
	for _, mtu := range []int{0, 1279, 1501, 9000} {
		if _, err := Sanitize([]byte(goodConfig), mtu); err == nil {
			t.Errorf("mtu %d must be refused", mtu)
		}
	}
	deep := strings.Repeat(`{"a":`, 40) + `1` + strings.Repeat(`}`, 40)
	cfg := `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"blackhole"}],"policy":` + deep + `}`
	if _, err := Sanitize([]byte(cfg), 1400); err == nil {
		t.Error("deep nesting must be refused")
	}
}

func TestRefusalMessagesNeverQuoteValues(t *testing.T) {
	cfg := `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"vless","settings":{"id":"SECRET-UUID-VALUE"}}],"routing":{"x":"geoip:SECRET"}}`
	_, err := Sanitize([]byte(cfg), 1400)
	if err == nil {
		t.Fatal("must be refused")
	}
	if strings.Contains(err.Error(), "SECRET") {
		t.Fatalf("the message quotes a value: %v", err)
	}
}

func TestRedactRemovesEverySecretAndBoundsTheLength(t *testing.T) {
	cfg := []byte(`{"outbounds":[{"settings":{"id":"11111111-2222-3333-4444-555555555555","address":"example.org"}}],"short":"abc"}`)
	secrets := secretsOf(cfg)
	msg := Redact("bad id 11111111-2222-3333-4444-555555555555 at example.org\nline two abc", secrets)
	for _, s := range []string{"11111111", "example.org"} {
		if strings.Contains(msg, s) {
			t.Fatalf("secret %q survived: %s", s, msg)
		}
	}
	if strings.ContainsAny(msg, "\n\r") {
		t.Fatal("newlines must be removed")
	}
	if got := Redact(strings.Repeat("x", 1000), nil); len(got) != 300 {
		t.Fatalf("length %d", len(got))
	}
}
