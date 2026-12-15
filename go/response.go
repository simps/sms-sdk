package sms

import (
	"bytes"
	"encoding/json"
	"fmt"
	"strconv"
	"strings"
	"unicode/utf8"
)

type Result struct {
	Code int    `json:"code"`
	Msg  string `json:"msg"`
}

type SendResult struct {
	Result
	MsgID      string            `json:"msg_id"`
	FailedData map[string]string `json:"failed_data,omitempty"`
}

type Balance struct {
	Balance string `json:"balance"`
	Num     string `json:"num,omitempty"`
}

type BalanceResult struct {
	Result
	Data Balance `json:"data"`
}

type Report struct {
	Ext    string `json:"ext"`
	MsgID  string `json:"msg_id"`
	Mobile string `json:"mobile"`
	Status string `json:"status"`
	Time   string `json:"time"`
	Price  string `json:"price"`
}

type Reply struct {
	Content string `json:"content"`
	Mobile  string `json:"mobile"`
	MsgID   string `json:"msg_id"`
	ReplyID string `json:"reply_id,omitempty"`
	Ext     string `json:"ext"`
	Time    string `json:"time"`
}

type PullResult[T any] struct {
	Result
	Data    string `json:"data"`
	Hash    string `json:"hash,omitempty"`
	Records []T    `json:"records"`
}

type ReportsResult = PullResult[Report]
type RepliesResult = PullResult[Reply]

type response struct {
	Result
	fields map[string]any
	status int
	raw    []byte
}

func (r *response) fail(kind, message string) error {
	return &Error{Kind: kind, Message: message, Code: r.Code, Status: r.status, Response: r.fields, Body: r.raw}
}

func (r *response) invalid() error {
	return r.fail("protocol", "invalid SMS response")
}

func parseResponse(status int, raw []byte) (*response, error) {
	r := &response{status: status, raw: raw}
	if utf8.Valid(raw) && json.Valid(raw) {
		decoder := json.NewDecoder(bytes.NewReader(raw))
		decoder.UseNumber()
		if decoder.Decode(&r.fields) != nil {
			r.fields = nil
		}
	}
	r.Msg, _ = r.fields["msg"].(string)
	code := fmt.Sprint(r.fields["code"])
	n, err := strconv.Atoi(code)
	if err == nil {
		r.Code = n
	}
	if status < 200 || status >= 300 {
		return nil, r.fail("http", fmt.Sprintf("HTTP %d", status))
	}
	if err != nil || strconv.Itoa(n) != code {
		return nil, r.invalid()
	}
	if r.Code != 0 {
		if r.Msg == "" {
			r.Msg = "SMS error " + code
		}
		return nil, r.fail("business", r.Msg)
	}
	return r, nil
}

func (r *response) sendResult(batch bool) (*SendResult, error) {
	var id string
	switch v := r.fields["msg_id"].(type) {
	case string:
		id = v
	case json.Number:
		if !strings.ContainsAny(v.String(), ".eE") {
			id = v.String()
		}
	}
	if id == "" {
		return nil, r.invalid()
	}
	result := &SendResult{Result: r.Result, MsgID: id}
	if batch {
		result.FailedData = map[string]string{}
		// The documentation uses [] for success, the upstream also emits {}.
		switch failed := r.fields["failed_data"].(type) {
		case []any:
			if len(failed) != 0 {
				return nil, r.invalid()
			}
		case map[string]any:
			if len(failed) != 0 {
				for mobile, reason := range failed {
					result.FailedData[mobile] = fmt.Sprint(reason)
				}
				r.fields["msg_id"] = id
				return result, r.fail("batch", "one or more recipients failed")
			}
		default:
			return nil, r.invalid()
		}
	}
	return result, nil
}

func parsePull[T any](r *response, parse func(string) ([]T, error)) (*PullResult[T], error) {
	data, ok := r.fields["data"].(string)
	if !ok {
		return nil, r.invalid()
	}
	records, err := parse(data)
	if err != nil {
		if failure, ok := err.(*Error); ok {
			return nil, r.fail(failure.Kind, failure.Message)
		}
		return nil, err
	}
	hash, _ := r.fields["hash"].(string)
	return &PullResult[T]{Result: r.Result, Data: data, Hash: hash, Records: records}, nil
}
