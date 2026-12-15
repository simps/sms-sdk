// Package sms provides a synchronous client for the Simps SMS gateway.
package sms

import (
	"bytes"
	"context"
	"crypto/hmac"
	"crypto/sha1"
	"crypto/tls"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
	"unicode/utf8"
)

const DefaultBaseURL = "https://api.simps.io/v1"

// GatewayAuth signs the final request target (including query) and UTF-8 body.
// It returns additional gateway headers, independently of the product signature.
type GatewayAuth func(method, target, body string) (map[string]string, error)

type Config struct {
	SpID        string
	Password    string
	BaseURL     string
	Timeout     time.Duration
	GatewayAuth GatewayAuth
}

// Client is safe for concurrent use if the supplied GatewayAuth is too.
type Client struct {
	config Config
	http   *http.Client
}

// Error contains the original response for reconciliation. Body may contain personal data.
type Error struct {
	Kind     string
	Message  string
	Status   int
	Code     int
	Response map[string]any
	Body     []byte
	cause    error
}

func (e *Error) Error() string { return "sms: " + e.Kind + ": " + e.Message }
func (e *Error) Unwrap() error { return e.cause }

func invalid(msg string) error {
	return &Error{Kind: "validation", Message: msg}
}

func valid(s string) bool {
	return utf8.ValidString(s) && strings.TrimSpace(s) != ""
}

func New(config Config) (*Client, error) {
	if !valid(config.SpID) || !valid(config.Password) {
		return nil, invalid("SpID and Password are required")
	}
	if config.BaseURL == "" {
		config.BaseURL = DefaultBaseURL
	}
	config.BaseURL = strings.TrimRight(config.BaseURL, "/")
	u, err := url.Parse(config.BaseURL)
	if err != nil || (u.Scheme != "https" && u.Scheme != "http") || u.Hostname() == "" ||
		u.User != nil || u.RawQuery != "" || u.Fragment != "" || u.ForceQuery {
		return nil, invalid("invalid BaseURL")
	}
	if config.Timeout < 0 {
		return nil, invalid("invalid Timeout")
	}
	if config.Timeout == 0 {
		config.Timeout = 10 * time.Second
	}
	// Even the report and reply GETs consume data. Avoid transparent replays on
	// reused sockets, HTTP/2 streams and redirects.
	transport := &http.Transport{
		Proxy:             http.ProxyFromEnvironment,
		DisableKeepAlives: true,
		TLSNextProto:      map[string]func(string, *tls.Conn) http.RoundTripper{},
	}
	return &Client{config: config, http: &http.Client{
		Transport:     transport,
		Timeout:       config.Timeout,
		CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse },
	}}, nil
}

func signature(method string, fields map[string]string, password string) string {
	query := url.Values{}
	for key, value := range fields {
		query.Set(key, value)
	}
	mac := hmac.New(sha1.New, []byte(password))
	io.WriteString(mac, method+"&%2F&"+strings.ReplaceAll(query.Encode(), "+", "%20"))
	return base64.StdEncoding.EncodeToString([]byte(hex.EncodeToString(mac.Sum(nil))))
}

func (c *Client) request(ctx context.Context, endpoint string, fields map[string]string) (*response, error) {
	method := http.MethodPost
	if fields == nil {
		fields = make(map[string]string)
		method = http.MethodGet
	}
	fields["sp_id"] = c.config.SpID
	fields["signature"] = signature(method, fields, c.config.Password)
	address := c.config.BaseURL + "/" + endpoint
	var body []byte
	if method == http.MethodPost {
		// All fields are strings validated before signing.
		body, _ = json.Marshal(fields)
	} else {
		query := url.Values{}
		for k, v := range fields {
			query.Set(k, v)
		}
		address += "?" + query.Encode()
	}

	req, err := http.NewRequestWithContext(ctx, method, address, bytes.NewReader(body))
	if err != nil {
		return nil, invalid("invalid request")
	}
	req.Header.Set("Accept", "application/json")
	if method == http.MethodPost {
		req.Header.Set("Content-Type", "application/json")
	}
	if auth := c.config.GatewayAuth; auth != nil {
		headers, err := auth(method, req.URL.RequestURI(), string(body))
		if err != nil {
			return nil, &Error{Kind: "auth", Message: "gateway authentication failed", cause: err}
		}
		for key, value := range headers {
			req.Header.Set(key, value)
		}
	}
	res, err := c.http.Do(req)
	if err != nil {
		return nil, &Error{Kind: "transport", Message: "SMS request failed", cause: err}
	}
	defer res.Body.Close()
	raw, err := io.ReadAll(res.Body)
	if err != nil {
		return nil, &Error{Kind: "transport", Message: "SMS response interrupted", Status: res.StatusCode, Body: raw, cause: err}
	}
	return parseResponse(res.StatusCode, raw)
}

type SingleRequest struct {
	Mobile  string
	Content string
	Ext     string
	UUID    string
	ReplyID string
}

type BatchRequest struct {
	Mobiles []string
	Content string
	Ext     string
}

func (c *Client) SendSingle(ctx context.Context, in SingleRequest) (*SendResult, error) {
	return c.send(ctx, "send-sms-single", []string{in.Mobile}, in.Content,
		map[string]string{"ext": in.Ext, "uuid": in.UUID, "reply_id": in.ReplyID})
}

// SendBatch returns both a result and an error of kind "batch" if the service
// rejected individual numbers. Use the result to reconcile the accepted batch.
func (c *Client) SendBatch(ctx context.Context, in BatchRequest) (*SendResult, error) {
	if len(in.Mobiles) < 1 || len(in.Mobiles) > 10000 {
		return nil, invalid("expected 1 to 10000 mobiles")
	}
	return c.send(ctx, "send-sms-batch", in.Mobiles, in.Content, map[string]string{"ext": in.Ext})
}

func (c *Client) send(ctx context.Context, endpoint string, mobiles []string, content string, fields map[string]string) (*SendResult, error) {
	for _, mobile := range mobiles {
		if !valid(mobile) || strings.Contains(mobile, ",") {
			return nil, invalid("expected one mobile per entry")
		}
	}
	for k, v := range fields {
		if v == "" {
			delete(fields, k)
		} else if !valid(v) {
			return nil, invalid("invalid " + k)
		}
	}
	content = strings.Trim(content, " \t\n\r\x00\v")
	if !valid(content) {
		return nil, invalid("invalid content")
	}
	fields["content"] = content
	if endpoint == "send-sms-single" {
		fields["mobile"] = mobiles[0]
	} else {
		fields["mobiles"] = strings.Join(mobiles, ",")
	}
	res, err := c.request(ctx, endpoint, fields)
	if err != nil {
		return nil, err
	}
	return res.sendResult(endpoint == "send-sms-batch")
}

func (c *Client) GetBalance(ctx context.Context) (*BalanceResult, error) {
	res, err := c.request(ctx, "balance", nil)
	if err != nil {
		return nil, err
	}
	data, _ := res.fields["data"].(map[string]any)
	balance, _ := data["balance"].(string)
	if balance == "" {
		return nil, res.invalid()
	}
	num, _ := data["num"].(string)
	return &BalanceResult{Result: res.Result, Data: Balance{Balance: balance, Num: num}}, nil
}

func (c *Client) GetReports(ctx context.Context) (*ReportsResult, error) {
	res, err := c.request(ctx, "report", nil)
	if err != nil {
		return nil, err
	}
	return parsePull(res, ParseReports)
}

func (c *Client) GetReplies(ctx context.Context) (*RepliesResult, error) {
	res, err := c.request(ctx, "get-reply", nil)
	if err != nil {
		return nil, err
	}
	return parsePull(res, ParseReplies)
}
