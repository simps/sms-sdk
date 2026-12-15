package sms

import (
	"fmt"
	"net/url"
	"regexp"
	"slices"
	"strings"
	"unicode/utf8"
)

var recordTime = regexp.MustCompile(`^(\d{14}|\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})$`)
var replyID = regexp.MustCompile(`^\d+$`)

func parseRows[T any](text string, parse func([]string) (T, bool)) ([]T, error) {
	data := strings.Trim(text, "\r\n")
	if data == "" {
		return []T{}, nil
	}
	rows := strings.Split(data, "|")
	records := make([]T, 0, len(rows))
	for i, row := range rows {
		record, ok := parse(strings.Split(row, ","))
		if !ok || !utf8.ValidString(row) {
			return nil, &Error{Kind: "protocol", Message: fmt.Sprintf("invalid SMS record %d", i+1), Body: []byte(text)}
		}
		records = append(records, record)
	}
	return records, nil
}

// ParseReports parses callback text or a report response's data field.
// The first six columns are common to all supported delivery reports.
func ParseReports(text string) ([]Report, error) {
	return parseRows(text, func(v []string) (Report, bool) {
		if len(v) < 6 || slices.Contains(v[1:6], "") || !recordTime.MatchString(v[4]) {
			return Report{}, false
		}
		return Report{Ext: v[0], MsgID: v[1], Mobile: v[2], Status: v[3], Time: v[4], Price: v[5]}, true
	})
}

// ParseReplies parses callback text or a reply response's data field.
// Callbacks without a message ID have an empty MsgID.
func ParseReplies(text string) ([]Reply, error) {
	return parseRows(text, func(v []string) (Reply, bool) {
		if (len(v) != 4 && len(v) != 5) || v[1] == "" {
			return Reply{}, false
		}
		content, err := url.QueryUnescape(v[0])
		if err != nil || !utf8.ValidString(content) {
			return Reply{}, false
		}
		reply := Reply{Content: content, Mobile: v[1]}
		switch {
		case len(v) == 4:
			reply.Ext, reply.Time = v[2], v[3]
		case !recordTime.MatchString(v[4]) && replyID.MatchString(v[4]):
			// Two-way callbacks append reply_id after the timestamp.
			reply.Ext, reply.Time, reply.ReplyID = v[2], v[3], v[4]
		default:
			reply.MsgID, reply.Ext, reply.Time = v[2], v[3], v[4]
		}
		return reply, recordTime.MatchString(reply.Time)
	})
}
