# Guard

## Paying with Google Pay and other payment apps

Payment apps may refuse to run while Guard's accessibility service is on. Before paying, use
**Shield > Pause for payment** or the **Pause for payment** Quick Settings tile. Then close and
reopen the payment app.

To let Guard turn itself back on after 5 minutes, run this once from a computer with USB debugging on:

    adb shell pm grant com.yy.guard android.permission.WRITE_SECURE_SETTINGS

After that, Guard also pauses by itself when you open Google Pay, Google Wallet, PhonePe, Paytm or
BHIM. If the app still complains, close and reopen it. Add other apps to `PAYMENT_APPS` in
`PaymentPause.kt`.

Turn USB debugging off afterwards, since some banking apps reject that too. Uninstalling Guard
removes this grant. While the Friend PIN is on, pausing requires this setup and is limited to
5 pauses a day.
