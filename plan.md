# Finance Tracker: Plan

## 1. Goal
A personal Android app that tracks money in the bank and in hand: what comes in, what goes out, by month and by year. Data stays on the phone.

## 2. Requirements
| # | Requirement | Version |
|---|---|---|
| R1 | Separate balances for Bank and Cash | v1 |
| R2 | Record money spent and received | v1 |
| R3 | Manual entry for cash | v1 |
| R4 | Monthly and yearly views | v1 |
| R5 | CSV export | v1 |
| R7 | Monthly summary of spending by category | v1 |
| R6 | Auto-import UPI payments (GPay, Paytm, BHIM) from bank SMS | v1 |

v1 includes SMS import. Notification reading is added only if SMS misses payments. Manual entry covers cash and anything not imported.

## 3. Money rules
- Every entry is either **Expense** or **Income**.
- Record a withdrawal or deposit once. The app saves two linked **Self transfer** entries together and excludes both from report totals.
- Each account starts with an opening balance. Current balance = opening + income - expenses.
- Store amounts as whole paise (`Long`), never floating point.

## 4. Screens
1. **Home:** bank balance, cash balance, this month's spent and received, recent transactions.
2. **Add:** amount, type, account, category, date, note. Amount field focused on open.
3. **History:** search and filter; edit or delete.
4. **Reports:** month and year switcher, totals, 12-month trend. Each month has a summary listing every category's amount and share of spending, largest first. Tap a category to see its entries. Self transfer is left out.
5. **Review:** confirm imported transactions.
6. **Settings:** accounts, opening balances, categories, export, backup.

## 5. Data model
**Account:** id (BANK / CASH, with fixed labels Indian Bank and Cash), openingBalancePaise, openingAt (start of the shared opening day in Asia/Kolkata)

**Category:** id, name, type (expense / income), excludeFromTotals

**Transaction:**

| Field | Notes |
|---|---|
| id | primary key |
| type | expense / income |
| amountPaise | always positive |
| accountId | bank or cash |
| categoryId | required once reviewed |
| payee, note | optional |
| timestamp | when it happened |
| source | manual / sms / notification |
| upiRef | used to block duplicates |
| needsReview | true for uncertain imports |
| transferKey | links both entries for one self transfer |

## 6. Tech stack
Kotlin, Jetpack Compose (including interactive charts), Room, WorkManager, JUnit. No backend.

## 7. UPI auto-import (v1)
UPI apps have no public API for your history, so read the **bank's** messages. This covers GPay, Paytm and BHIM payments made from your bank account.

1. In Review, enter the last four digits on the phone and enable incoming SMS import. Request `RECEIVE_SMS` for new messages. Only run a past-message scan on explicit request with `READ_SMS`.
2. Match Indian Bank sender IDs in the form `XX-INDBNK-X` (variable letters) and verify the account's last four digits.
3. Parse amount, debit or credit, payee, date and UPI reference with one regex per bank format.
4. Skip previously seen references, including dismissed items. If a reference is unavailable, use a fingerprint of the message. Keep extracted fields in Room without saving the SMS body.
5. Queue matches for category selection and confirmation in Review. Ignore OTPs, offers and failed payments. Check manually entered payments before confirming, since they may lack a reference.
6. Reset tracking clears entries, pending items and duplicate keys together. It keeps categories and the SMS import setting.

**Bank SMS formats** (debit card only, no credit card)
- Sent: `Sent Rs.X from A/c *NNNN on dd-MM-yy to PAYEE.RRN n.Avl Bal Rs.Y`
- Received: `Your A/c *NNNN is credited with Rs.X on dd-MM-yy by PAYEE. RRN n. Available balance is Rs. Y`
- Compare the SMS balance with the app's bank balance and flag any mismatch: it usually means a missed transaction.
- Require a 12-digit RRN and preserve leading zeros. Flag missing or malformed references for review.
- Combine the bank's date and the SMS arrival time in Asia/Kolkata. Ignore payments before the selected opening date even if the SMS arrives later.

**Gaps to check**
- Some banks skip SMS for small UPI amounts. Test with a small payment. A `NotificationListenerService` can fill the gap.
- Wallet and UPI Lite payments may not produce a bank SMS. Add them by hand, or keep them as separate accounts.
- If you import old messages, set the opening balance as of the earliest imported date, or balances will be wrong.

## 8. CSV export
Columns: `date, time, type, amount, account, category, payee, note, source, upi_ref`

- Export a month, a year or everything, using the Android file picker.
- Quote fields properly, and prefix text starting with `= + - @` with `'` so spreadsheets don't run it as a formula.
- CSV includes confirmed ledger rows, including both transfer legs. Import `upi_ref` as Text in Excel to preserve leading zeros. Excel's legacy text importer can split quoted multiline notes.

### Backup and recovery
- Open Accounts → Export and backup. Choose a private destination using the system picker. CSV files are unencrypted.
- Create a password-protected `.pft` backup of accounts, categories, transactions, SMS preferences, pending reviews and duplicate keys. Keep the password separately. The file limit is 16 MiB.
- Choose a backup from Accounts or the first-run opening balance screen. Unlock and review the preview. Confirming replaces all local records in one transaction. Back up newer changes first.
- Android SMS permissions are device-specific. Check Review after restoring on a new phone.

## 9. Build order
- [x] **M0:** verify incoming SMS reception on the CMF Phone 1
- [x] **M1:** project setup, database, accounts and opening balances
- [x] **M2:** SMS parser with tests on anonymised samples
- [x] **M3:** Home, manual entry, searchable History, editing, deletion and confirmed tracking reset
- [x] **M4:** SMS receiver, duplicate check, Review screen and optional inbox scan
- [x] Verify background delivery with an actual Indian Bank alert and compare against the bank statement
- [x] **M5:** monthly and yearly reports, interactive calendar-year trend, category shares and transaction drill-down
- [x] **M6:** CSV export and backup/restore
- [ ] Use v1 daily, note any missed payments
- [ ] **Later:** notification reading, if payments are being missed

## 10. Done when
- App balances match your bank statement and the cash you count.
- An ATM withdrawal added as two Self transfer entries changes both balances but not total spending.
- Monthly totals for a year add up to the yearly total.
- The same SMS processed twice creates one transaction.
- The CSV opens correctly in a spreadsheet.
