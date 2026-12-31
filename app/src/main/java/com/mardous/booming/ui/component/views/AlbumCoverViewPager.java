/*
 * Copyright (c) 2024 Christians Martínez Alvarado
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.mardous.booming.ui.component.views;

import android.content.Context;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.Scroller;

import androidx.annotation.NonNull;
import androidx.viewpager.widget.ViewPager;

import com.mardous.booming.util.Preferences;

import java.lang.reflect.Field;

/**
 * @author Christians M. A. (mardous)
 */
public class AlbumCoverViewPager extends ViewPager {

	/** How long a cover slides when the song changes. ViewPager's own 200 ms is over before it is seen. */
	private static final int SLIDE_MS = 450;
	private static final Interpolator SLIDE = new PathInterpolator(0.2f, 0f, 0f, 1f);
	private static final Interpolator RELEASE = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

	private boolean allowSwiping;
	private SlideScroller slideScroller;
	/** A song change starts from rest, a swipe or another change on top of it is already moving. */
	private boolean fromRest;

	public AlbumCoverViewPager(@NonNull Context context) {
		this(context, null);
	}

	public AlbumCoverViewPager(@NonNull Context context, AttributeSet attrs) {
		super(context, attrs);
		setAllowSwiping(Preferences.INSTANCE.getSwipeOnCover());
		try {
			// There is no other way to set it. The field is kept in proguard-rules.pro.
			Field scroller = ViewPager.class.getDeclaredField("mScroller");
			scroller.setAccessible(true);
			slideScroller = new SlideScroller(context, new Interpolator[]{SLIDE});
			scroller.set(this, slideScroller);
		} catch (ReflectiveOperationException e) {
			Log.w("AlbumCoverViewPager", "Covers slide at the speed of ViewPager", e);
		}
	}

	@Override
	public void setCurrentItem(int item, boolean smoothScroll) {
		fromRest = slideScroller != null && slideScroller.isFinished();
		super.setCurrentItem(item, smoothScroll);
		fromRest = false;
	}

	private class SlideScroller extends Scroller {

		private final Interpolator[] current;

		SlideScroller(Context context, Interpolator[] current) {
			super(context, input -> current[0].getInterpolation(input));
			this.current = current;
		}

		@Override
		public void startScroll(int startX, int startY, int dx, int dy, int duration) {
			current[0] = fromRest ? SLIDE : RELEASE;
			super.startScroll(startX, startY, dx, dy, Math.max(duration, SLIDE_MS));
		}
	}

	public void setAllowSwiping(boolean allowSwiping) {
		this.allowSwiping = allowSwiping;
	}

	@Override
	public boolean onTouchEvent(MotionEvent ev) {
		if (allowSwiping) {
			return super.onTouchEvent(ev);
		}
		return true;
	}
}
