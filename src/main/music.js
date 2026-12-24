'use strict';

const NAMED = /\bofficial\s+(?:\w+\s+)?(?:music|lyrics?)\s+video\b|\bofficial\s+(?:music|lyrics?)\b/i;
const LOOKS_LIKE = /\bofficial\s+(?:\w+\s+)?(?:video|audio|visuali[sz]er)\b|\b(?:music|lyrics?)\s+video\b|[([](?:official|lyrics?|audio|m\/?v|visuali[sz]er)[)\]]/i;
const CHANNEL = /\s-\sTopic$|VEVO$/i;
const SITE = /^https?:\/\/(?:music\.youtube\.com|(?:[\w-]+\.)?soundcloud\.com|[\w-]+\.bandcamp\.com)\//i;

/**
 * Is this a song or music video? The site's own category decides when there is one, so a gaming
 * video that only talks about a music video stays out. Same rules as Music in the Android app (Rules.kt).
 */
function isMusic(item) {
  if (!item) return false;
  const title = String(item.title || '');
  const channels = [item.uploader, item.meta && item.meta.channel].map((c) => String(c || ''));
  if (channels.some((c) => CHANNEL.test(c)) || SITE.test(item.url || '') || NAMED.test(title)) return true;
  const categories = (item.meta && item.meta.categories) || [];
  if (categories.length) return categories.some((c) => /^music$/i.test(c));
  return LOOKS_LIKE.test(title);
}

module.exports = { isMusic };
