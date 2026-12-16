/**
 * ProductRepository
 * 個別Kindle商品ページから価格・ポイント情報を抽出する
 *
 * 実ページ確認済みの表示パターン:
 *   - Kindle価格: ¥906 (28pt) 形式（buyboxエリア）
 *   - 定価: Print List Price: ¥924 / 参考価格: ¥924
 *   - ポイント: Amazon Points: +28 pt (3%) Time Limited Points
 */

const EXCLUDED_CONTAINER_SELECTOR = [
  '#books-deals-explorer-card_DetailPage_0',
  '[id^="books-deals-explorer-card"]',
  '[id^="books-deals-promo-widgets"]',
  '[id^="mangaPromotionsBanner"]',
  '[id^="promotionsBanner"]',
  '[id^="sims-"]',
  'bds-carousel-item'
].join(', ');

/**
 * 要素がキャンペーンカルーセル等の除外対象コンテナ内にあるか判定する
 * @param {Element|null} el
 * @returns {boolean}
 */
function isInsideExcludedContainer(el) {
  return Boolean(el?.closest?.(EXCLUDED_CONTAINER_SELECTOR));
}

/**
 * セレクタに一致する要素のうち除外対象コンテナ外のものを返す
 * @param {Document} doc
 * @param {string} selector
 * @returns {Element[]}
 */
function querySafeElements(doc, selector) {
  const rawEls = typeof doc.querySelectorAll === 'function'
    ? Array.from(doc.querySelectorAll(selector))
    : [doc.querySelector?.(selector)].filter(Boolean);
  return rawEls.filter(el => !isInsideExcludedContainer(el));
}

/**
 * Buybox周辺のルート要素を取得する
 * @param {Document} doc
 * @param {boolean} includeCenterCol
 * @returns {Element[]}
 */
function getBuyboxRoots(doc, includeCenterCol = false) {
  const rootSelectors = [
    '#buybox-top-container',
    '#buybox',
    '#Ebooks-desktop-KINDLE_ALC-prices',
    '#corePrice_feature_div',
    '#corePrice_desktop',
    '#corePriceDisplay_mobile_feature_div',
    '#mobile_buybox',
    '#rightCol'
  ];
  if (includeCenterCol) {
    rootSelectors.push('#centerCol');
  }

  const found = [];
  for (const selector of rootSelectors) {
    const els = querySafeElements(doc, selector);
    for (const el of els) {
      if (!found.includes(el)) {
        found.push(el);
      }
    }
  }

  // 他のルート要素に包含されている重複要素を除外
  return found.filter(el => !found.some(other => other !== el && typeof other.contains === 'function' && other.contains(el)));
}

/**
 * Buybox周辺から除外ウィジェット・script/styleを除いたテキストを取得する
 * Buyboxコンテナが存在しないモックDocumentでは doc.body.textContent にフォールバックする
 * @param {Document} doc
 * @param {boolean} includeCenterCol
 * @returns {string}
 */
function getScopedText(doc, includeCenterCol = false) {
  const roots = getBuyboxRoots(doc, includeCenterCol);
  if (roots.length === 0) {
    return doc.body?.textContent ?? '';
  }

  const chunks = [];
  for (const root of roots) {
    if (typeof root.cloneNode === 'function') {
      const clone = root.cloneNode(true);
      if (typeof clone.querySelectorAll === 'function') {
        clone.querySelectorAll(`${EXCLUDED_CONTAINER_SELECTOR}, script, style`).forEach(node => node.remove());
      }
      chunks.push(clone.textContent ?? '');
    } else {
      chunks.push(root.textContent ?? '');
    }
  }

  return chunks.join(' ');
}

/**
 * 価格文字列（例: "¥1,234", "9パーセントの割引で￥880", "880"）から数値に変換する
 * @param {string} text
 * @returns {number|null}
 */
function parsePrice(text) {
  if (!text) return null;
  const trimmed = text.trim();
  const yenMatch = trimmed.match(/[¥￥]\s*([\d,]+)/);
  if (yenMatch) {
    const num = parseInt(yenMatch[1].replace(/,/g, ''), 10);
    return isNaN(num) ? null : num;
  }
  const plainMatch = trimmed.match(/^([\d,]+)(?:\.\d+)?$/);
  if (plainMatch) {
    const num = parseInt(plainMatch[1].replace(/,/g, ''), 10);
    return isNaN(num) ? null : num;
  }
  return null;
}

/**
 * DocumentからKindle現在価格を取得する
 * @param {Document} doc
 * @returns {number|null}
 */
function extractCurrentPrice(doc) {
  const selectors = [
    '#buybox .apex-pricetopay-value .a-price-whole',
    '.apex-core-price-identifier .apex-pricetopay-value .a-price-whole',
    '#buybox .kindle-price .a-price .a-offscreen',
    '#buybox .kindle-price .a-price-whole',
    '#kindle-instant-order-update .a-price .a-offscreen',
    '#buybox [data-action="show-all-offers-display"] .a-price .a-offscreen',
    '#corePrice_desktop .apex-pricetopay-value .a-price-whole',
    '#corePrice_desktop .a-price .a-offscreen',
    '#corePrice_feature_div .apex-pricetopay-value .a-price-whole',
    '#corePrice_feature_div .a-price .a-offscreen',
    '.ebook-price-value',                        // Kindle ALC形式: <span class="ebook-price-value"> ￥418 </span>
    '#kindle-price',                             // KU/Prime対象書: <span id="kindle-price"> ￥1,200 </span>
    '#corePriceDisplay_mobile_feature_div .apex-pricetopay-value .a-price-whole',
    '#corePriceDisplay_mobile_feature_div .a-price .a-offscreen',
    '#ebooks-instant-order-update .a-price .a-offscreen',
    '#mobile_buybox .apex-pricetopay-value .a-price-whole',
    '#mobile_buybox .a-price .a-offscreen',
    '#priceblock_ourprice',
  ];

  for (const selector of selectors) {
    const els = querySafeElements(doc, selector);
    for (const el of els) {
      const price = parsePrice(el.textContent);
      if (price !== null) return price;
    }
  }

  return null;
}

/**
 * Documentから定価（Paper版参考価格）を取得する
 * @param {Document} doc
 * @returns {number|null}
 */
function extractListPrice(doc) {
  const selectors = [
    '.print-list-price .a-price .a-offscreen',
    '.print-list-price .a-offscreen',
    '.basisPrice .a-offscreen',
    '#basis-price',                              // Kindle ALC形式: <td id="basis-price">￥836</td>
    '.apex-basisprice-value .a-offscreen',        // 紙の本の価格（apexウィジェット形式）
    '.centralizedApexBasisPriceCSS .apex-basisprice-value .a-offscreen',
    // buybox内にスコープを限定（他エディション価格の誤検出防止）
    '#corePrice_feature_div .a-text-price .a-offscreen',
    '#corePrice_desktop .a-text-price .a-offscreen',
    '#buybox .a-text-price .a-offscreen',
    '#corePriceDisplay_mobile_feature_div .a-text-price .a-offscreen',
    '#mobile_buybox .a-text-price .a-offscreen',
  ];

  for (const selector of selectors) {
    const els = querySafeElements(doc, selector);
    for (const el of els) {
      const price = parsePrice(el.textContent);
      if (price !== null) return price;
    }
  }

  // テキスト検索でフォールバック: "Print List Price: ¥924" / "参考価格: ¥924"
  const scopedText = getScopedText(doc, false);
  const listPriceMatch = scopedText.match(/(?:Print List Price|参考価格|紙の本の価格|印刷版の価格)[:\s：]*[¥￥]\s*([\d,]+)/);
  if (listPriceMatch) {
    const price = parseInt(listPriceMatch[1].replace(/,/g, ''), 10);
    if (!isNaN(price)) return price;
  }

  return null;
}

/**
 * Documentからポイント情報を取得する
 * @param {Document} doc
 * @returns {{ pointAmount: number, pointRate: number }}
 */
function extractPoints(doc) {
  const selectors = [
    '#aip-buybox-display-text',          // 期間限定ポイント含む AllInclusivePoints 表示 (+84 pt (3%) 形式)
    '#buybox .loyalty-points span',
    '#buybox [id*="loyalty"] span',
    '#corePrice_desktop [class*="loyalty"] span',
    '#corePrice_feature_div [class*="loyalty"] span',
    '.priceBadging-point-text',
    '#points_feature_div',
    '#loyaltyPoints_feature_div',
    '#mobile_buybox [class*="loyalty"]',
    '#mobile_buybox [id*="loyalty"]',
    '#corePriceDisplay_mobile_feature_div [class*="loyalty"]',
    '.loyalty-points'
  ];

  for (const selector of selectors) {
    const els = querySafeElements(doc, selector);
    for (const el of els) {
      const text = el.textContent;
      const result = parsePointText(text);
      if (result) return result;
    }
  }

  // テキスト検索でフォールバック: "Amazon Points: +28 pt (3%)" / "獲得予定ポイント: +28 pt (3%)"
  const scopedText = getScopedText(doc, false);
  const pointsMatch = scopedText.match(/(?:Amazon Points|獲得予定ポイント|獲得ポイント|ポイント)[:\s：]+\+?([\d,]+)\s*(?:pt|ポイント)\s*[（(]\s*(\d+(?:\.\d+)?)%\s*[）)]/i);
  if (pointsMatch) {
    return {
      pointAmount: parseInt(pointsMatch[1].replace(/,/g, ''), 10),
      pointRate: parseFloat(pointsMatch[2])
    };
  }

  return { pointAmount: 0, pointRate: 0 };
}

/**
 * Documentからクーポン情報を取得する
 * 例: "Coupon:        39% off Terms" や "クーポン：39%OFF"
 *
 * 誤検出防止の戦略:
 * 1. クーポン専用の既知セレクタ（#couponFeature 等）は除外コンテナ外から安全に検索
 * 2. クーポン取得済み状態: .promotions-unified-label は bds-promotions-unified-label の Shadow DOM 内にあり
 *    doc.querySelector() では到達不可。生の HTML テキストの主要商品情報領域から "XX% OFF適用済" を検索する
 * 3. テキスト検索フォールバックは Buybox/CenterCol 内の "Coupon:" / "クーポン:" (コロン必須) パターンのみ使用
 *    → "✨ 50% OFF Coupon Festival" や他ウィジェットのキャンペーンバナーを誤検出しない
 * @param {Document} doc
 * @param {string} htmlText - fetch で取得した生の HTML テキスト（Shadow DOM 貫通検索用）
 * @returns {{ couponRate: number|null, couponAmount: number|null }}
 */
function extractCoupon(doc, htmlText = '') {
  // クーポン専用の既知セレクタは除外コンテナ外から検索（誤検出リスクなし）
  const couponSelectors = [
    '#couponFeature',
    '#couponBadge',
    '.couponBadge',
    '#sns-spp-coupon-badge-id',
    '.couponLabelText',      // 動的ID形式 (id="couponTextpctch...") のクーポンテキスト: "39% OFF"
    '[id^="couponText"]',    // 上記のIDプレフィックス指定（クラスがない場合のフォールバック）
    '#vpcButton',
    '[id*="couponBadge"]'
  ];

  for (const selector of couponSelectors) {
    const els = querySafeElements(doc, selector);
    for (const el of els) {
      const text = el.textContent;
      const rateMatch = text.match(/(\d+)%\s*(?:off|割引|OFF)/i);
      if (rateMatch) {
        return { couponRate: parseInt(rateMatch[1], 10), couponAmount: null };
      }
      const amountMatch = text.match(/[¥￥]\s*([\d,]+)\s*(?:off|割引|OFF)/i);
      if (amountMatch) {
        return { couponRate: null, couponAmount: parseInt(amountMatch[1].replace(/,/g, ''), 10) };
      }
    }
  }

  // クーポン取得済み状態: "XX% OFF適用済" は bds-promotions-unified-label の Shadow DOM 内にあるため
  // DOMParser で解析後は doc.querySelector() では到達不可。生のHTMLテキストから直接検索する。
  // カルーセル・年末祭ウィジェット・まとめ買いウィジェット・レコメンド内の誤検出を防ぐため範囲を限定する。
  if (htmlText) {
    const startCandidates = [
      htmlText.indexOf('id="dp-container"'),
      htmlText.indexOf('id="buybox-top-container"')
    ].filter(idx => idx >= 0);
    const startIdx = startCandidates.length > 0 ? Math.min(...startCandidates) : 0;

    const endMarkers = [
      '<bds-carousel-item',
      'id="books-deals-explorer-card',
      'id="books-deals-promo-widgets',
      'id="sims-'
    ];
    const endCandidates = endMarkers
      .map(marker => htmlText.indexOf(marker, startIdx))
      .filter(idx => idx > startIdx);
    const endIdx = endCandidates.length > 0 ? Math.min(...endCandidates) : htmlText.length;

    const searchArea = htmlText.slice(startIdx, endIdx);
    const claimedMatch = searchArea.match(/(\d+)%\s*OFF適用済/);
    if (claimedMatch) {
      return { couponRate: parseInt(claimedMatch[1], 10), couponAmount: null };
    }
  }

  // フォールバック: Buybox/CenterCol内から "Coupon: 39% off" / "クーポン：39%OFF" 形式を検索
  // "Coupon:" のコロンを必須にすることで "Coupon Festival" 等のバナーを誤検出しない
  const scopedText = getScopedText(doc, true);
  const couponRateMatch = scopedText.match(/(?:Coupon|クーポン)[:：]\s*(\d+)%\s*(?:off|割引|OFF)/i);
  if (couponRateMatch) {
    return { couponRate: parseInt(couponRateMatch[1], 10), couponAmount: null };
  }
  const couponAmountMatch = scopedText.match(/(?:Coupon|クーポン)[:：]\s*[¥￥]\s*([\d,]+)\s*(?:off|割引|OFF)/i);
  if (couponAmountMatch) {
    return { couponRate: null, couponAmount: parseInt(couponAmountMatch[1].replace(/,/g, ''), 10) };
  }

  return { couponRate: null, couponAmount: null };
}

/**
 * KindleUnlimited / Prime Reading 対象かどうかを判定する
 * @param {Document} doc
 * @returns {boolean}
 */
function extractIsKindleUnlimited(doc) {
  const kuSelectors = [
    '#borrow-button',
    '.ku-promo-message',
    '#ku-read-for-free-button',
    '#kindle-unlimited-logo',
    '[id*="ku-borrow"]',
    '#ebooks-read-for-free',
    '#buybox .a-icon-kindle-unlimited',
    '#tmm-grid-swatch-KINDLE .a-icon-kindle-unlimited'
  ];
  return kuSelectors.some(selector => querySafeElements(doc, selector).length > 0);
}

/**
 * ポイントテキストを解析する
 * 例: "+28 pt (3%)" or "28 pt (3%)" or "28pt" or "28ポイント (3%)"
 * @param {string} text
 * @returns {{ pointAmount: number, pointRate: number }|null}
 */
function parsePointText(text) {
  if (!text) return null;

  // "+28 pt (3%)" / "28ポイント (3%)" パターン
  const fullMatch = text.match(/\+?([\d,]+)\s*(?:pt|ポイント)\s*[（(]\s*(\d+(?:\.\d+)?)%\s*[）)]/i);
  if (fullMatch) {
    return {
      pointAmount: parseInt(fullMatch[1].replace(/,/g, ''), 10),
      pointRate: parseFloat(fullMatch[2])
    };
  }

  // "(28pt)" / "28ポイント" パターン（Kindleタイトル横表示など）
  const shortMatch = text.match(/\(?\+?([\d,]+)\s*(?:pt|ポイント)\)?/i);
  if (shortMatch) {
    return {
      pointAmount: parseInt(shortMatch[1].replace(/,/g, ''), 10),
      pointRate: 0 // 率は別途計算
    };
  }

  return null;
}

/**
 * 商品ページをfetchして価格・ポイント情報を返す
 * @param {string} asin
 * @returns {Promise<{ currentPrice: number|null, listPrice: number|null, pointAmount: number, pointRate: number }>}
 */
export async function fetchProductInfo(asin) {
  const url = `https://www.amazon.co.jp/dp/${asin}`;
  const response = await fetch(url, {
    credentials: 'include',
    headers: {
      'Accept': 'text/html'
    }
  });

  if (!response.ok) {
    throw new Error(`Fetch failed: ${response.status} ${url}`);
  }

  const html = await response.text();
  const parser = new DOMParser();
  const doc = parser.parseFromString(html, 'text/html');

  const currentPrice = extractCurrentPrice(doc);
  const listPrice = extractListPrice(doc);
  const { pointAmount, pointRate } = extractPoints(doc);
  const { couponRate, couponAmount } = extractCoupon(doc, html);
  const isKindleUnlimited = extractIsKindleUnlimited(doc);

  console.log(`[KindleChecker] ASIN=${asin}`, { currentPrice, listPrice, pointAmount, pointRate, couponRate, couponAmount, isKindleUnlimited });

  return { currentPrice, listPrice, pointAmount, pointRate, couponRate, couponAmount, isKindleUnlimited };
}
