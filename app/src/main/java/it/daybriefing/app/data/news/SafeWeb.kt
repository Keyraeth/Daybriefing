package it.daybriefing.app.data.news

// Il blocco di pubblicità e tracciatori è in data/web/ContentFilter.kt (liste EasyList).

/**
 * Script iniettato nelle pagine (anche negli iframe dei gestori del consenso): prova a premere
 * "Rifiuta" / "Solo necessari" dei banner dei cookie più diffusi (OneTrust, Didomi, Cookiebot, Iubenda,
 * Quantcast, Sourcepoint, Usercentrics...) e, se non ci riesce, nasconde il banner e sblocca lo scorrimento.
 * Non accetta mai nulla.
 */
object ConsentScript {
    val JS: String = """
(function () {
  if (window.__dbConsent) return; window.__dbConsent = true;
  var selectors = [
    '#onetrust-reject-all-handler', '.ot-pc-refuse-all-handler',
    '#didomi-notice-disagree-button', '.didomi-continue-without-agreeing',
    '#CybotCookiebotDialogBodyButtonDecline', '#CybotCookiebotDialogBodyLevelButtonLevelOptinDeclineAll',
    '.iubenda-cs-reject-btn', '[data-testid="uc-deny-all-button"]', '.fc-cta-do-not-consent',
    '.sp_choice_type_REJECT_ALL', '.sp_choice_type_13', '.cmpboxbtnno', '#cmpwelcomebtnno', '.cc-deny',
    '.cky-btn-reject', '#cookiescript_reject', '.osano-cm-denyAll', '#truste-consent-required',
    '.qc-cmp2-summary-buttons button[mode="secondary"]', 'button[aria-label="Rifiuta tutto"]', 'button[aria-label="Reject all"]'
  ];
  var words = /^(rifiuta( tutt[io])?|rifiuto|nega( tutto)?|non accetto|continua senza accettare|solo (i )?(cookie )?necessari|accetta solo (i )?necessari|reject( all)?|decline( all)?|deny( all)?|refuse( all)?|only necessary|necessary only|continue without accepting)$/i;
  var containers = [
    '#onetrust-banner-sdk', '#onetrust-consent-sdk', '#didomi-host', '#CybotCookiebotDialog', '#iubenda-cs-banner',
    '.qc-cmp2-container', '#usercentrics-root', '.fc-consent-root', '[id^="sp_message_container"]', '#cmpbox',
    '#cmpbox2', '.cc-window', '.cky-consent-container', '#cookiescript_injected', '.osano-cm-window', '#truste-consent-track'
  ];
  function tryReject() {
    for (var i = 0; i < selectors.length; i++) {
      var b = document.querySelector(selectors[i]);
      if (b && b.offsetParent !== null) { b.click(); return true; }
    }
    var buttons = document.querySelectorAll('button, a[role="button"], [role="button"], input[type="button"]');
    for (var j = 0; j < buttons.length; j++) {
      var t = (buttons[j].innerText || buttons[j].value || '').trim();
      if (t.length < 45 && words.test(t)) { buttons[j].click(); return true; }
    }
    return false;
  }
  function hideBanners() {
    var hidden = false;
    containers.forEach(function (s) {
      document.querySelectorAll(s).forEach(function (e) { e.style.setProperty('display', 'none', 'important'); hidden = true; });
    });
    if (hidden) {
      document.documentElement.style.setProperty('overflow', 'auto', 'important');
      if (document.body) document.body.style.setProperty('overflow', 'auto', 'important');
    }
  }
  var tries = 0;
  var timer = setInterval(function () {
    tries++;
    if (tryReject() || tries > 20) { clearInterval(timer); setTimeout(hideBanners, 800); }
    if (tries === 8) hideBanners();
  }, 500);
})();
""".trimIndent()
}
