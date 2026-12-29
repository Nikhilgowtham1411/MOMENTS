// Google Apps Script that sends the Moments email codes from your own Gmail.
// Script property SECRET must match the Worker secret OTP_SECRET. Never write it here.
function doPost(e) {
  var reply = function (ok) { return ContentService.createTextOutput(JSON.stringify({ ok: ok })).setMimeType(ContentService.MimeType.JSON); };
  var b = JSON.parse(e.postData.contents);
  var secret = PropertiesService.getScriptProperties().getProperty('SECRET');
  if (!secret || b.secret !== secret || !/^[0-9]{6}$/.test(b.code)) return reply(false);
  MailApp.sendEmail({
    to: b.to,
    name: 'Moments',
    subject: 'Your Moments code: ' + b.code,
    body: 'Your Moments code is ' + b.code + '. It works for 10 minutes.\n\nIf you did not ask for it, ignore this mail.'
  });
  return reply(true);
}

// Run this once by hand so Google asks you to allow sending mail.
function allow() {
  MailApp.getRemainingDailyQuota();
}
