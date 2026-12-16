# Banking data protection: inventory and rollout

Status: encryption foundation and receipt snapshot masking implemented. The
existing account master and vendor write paths are **not cut over**. Enabling
the crypto bean does not encrypt those records. Do not treat this change as
an application-wide protection rollout.

## Source inventory

| Source | Fields requiring review or protection | Paths and consumers |
| --- | --- | --- |
| `vendor_bank_details` (V11) | Account and beneficiary names, bank and branch names, account number, IFSC, SWIFT, IBAN, UPI, bank address/country, free-form notes | Vendor form/view, vendor standard DTOs, editing and cloning; ownership via vendor |
| `bank_account_master` (V40) | Bank name, account holder, account number, IFSC, branch; review display name/notes for personal data | Settings master, purchase/sales selectors, account overview and ledgers, report joins, bill and expense payments, receipt banking links |
| `invoice_payments` (V10, V40) | Historical bank name, account-name snapshot, nominally masked account number; review transaction/cheque references for retention | Payment Received form/detail, payment API, historical reports; storage and reads now redact the account snapshot, but existing database content is unchanged |
| Free-form business record notes, documents, invoice templates, import files, attachments and exports | Unknown content; may contain complete payment instructions or identifiers | Requires tenant-approved content inventory. Do not automatically scan or export production documents from developer workstations |
| Bank ledger and accounting records | Account foreign key, money, dates, posting/transfer state, document references | Retain without field encryption as operational metadata; preserve joins and public-label handling |
| IRP integration credentials | Transport credentials and tokens; not ordinary banking fields | Existing IRP encryption scheme remains unchanged; review integration secret ownership and approved secret store independently |

Source searches did not establish dedicated Customer, Employee, Payroll or
Organization bank-detail entities. This is not proof those domains contain no
free-form or attachment banking data. No production schema or object storage
was inspected. Review templates, receipts, exports, configured upload storage
and historic database snapshots during staging inventory.

## Crypto foundation

The versioned `BANK1` envelope carries a key version, wrapped data key, random
96-bit nonce and authenticated ciphertext (including the 128-bit GCM tag).
The cipher uses AES-256-GCM and binds tenant, entity, stable record identity,
field and key version via AAD. Invalid ciphertext never falls back to plaintext.
The AWS provider generates an independent AES-256 data key per field and requests
KMS decryption against the exact configured key ARN and tenant context. Use the
standard workload credential chain. Do not use real banking data in unit tests.

Optional Spring bean configuration:

- `IRAL_BANKING_CRYPTO_ENABLED=true`
- `IRAL_BANKING_CRYPTO_REGION`: KMS region
- `IRAL_BANKING_CRYPTO_ACTIVE_VERSION`: active identifier, e.g. `v2`
- `IRAL_BANKING_CRYPTO_KEY_ARNS`: comma-separated `version=KMS-key-ARN` entries,
  including all retained versions

Use immutable key ARNs (not aliases) and separate environment keys. Limit IAM
to the specific approved keys and `kms:GenerateDataKey` / `kms:Decrypt`, scoped
by the application encryption context where feasible. The KMS encryption context
contains an internal organization ID; never put private banking values into it.
The bean is opt-in and validates its mapping when enabled. Requiring it at
production startup and verifying KMS reachability are cutover gates, not
implemented here.

## Cutover gates (not executed)

1. Approve the inventory, reporting/document exceptions, key policy, rollout
   window, and backup/replica/binlog retention plan.
2. In staging, introduce nullable encrypted columns with sufficient capacity
   (the current envelope allows 32,768 ASCII characters) and a server-generated
   immutable bank-record identifier. Bind vendor records to their tenant and
   target bank record, including when cloning.
3. Coordinate writers so old instances cannot write plaintext. Use controlled,
   tenant-scoped migration batches with an idempotent checkpoint, masked
   verification, and no sensitive log values. Verify existing envelopes with
   the exact context instead of encrypting ciphertext again. Verify counts and
   tamper/cross-tenant tests before switching reads. Require approved change
   control before irreversible plaintext deletion. A rollback may pause the
   rollout; it must not copy plaintext back into active storage.
4. Replace master DTO projections and raw JDBC reads with masked DTOs. Treat
   omitted values as unchanged, reject masked replacements and ciphertext
   inputs. Bind dedicated reveal routes to existing object authorization and
   explicit permissions, including for administrators. Audit before releasing
   plaintext; no browser or intermediary caching. Enforce HTTPS through
   deployment infrastructure, review CORS/session controls, and add rate limits.
5. Test signed-in and cross-organization access, ordinary reporting, invoice
   payment instructions, uploads, approved exports, finance workflows and
   responsive screens. For recipient banking instructions, separate authorized
   document generation from ordinary report export. Maker-checker needs a
   pending/active boundary before approval can affect any payment.
6. Add a distinct managed HMAC key only for approved exact-match lookup use
   cases; do not derive indexes from the AES key or lose leading zeroes.
7. Review RDS TLS/encryption, IAM, object storage policies, log redaction,
   CloudFront cache rules, and dependency-vulnerability results before rollout.

### Rotation and recovery

Keep previous key-version mappings and KMS permissions while any database row
or retained backup depends on them. Switch the active version for new writes,
then run a separately approved scoped job that decrypts old data using its
original context and re-encrypts with the active version. Persist progress and
verification counts on the same transaction boundary as each update. Rehearse
restore using historical keys. KMS internal key rotation is distinct from
application re-encryption. The cipher supports rotation of individual values;
the batch job and retirement controls remain to be built.
