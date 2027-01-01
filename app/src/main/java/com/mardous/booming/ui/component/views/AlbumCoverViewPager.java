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
import android.view.VelocityTracker;
import android.widget.Scroller;

import androidx.annotation.NonNull;
import androidx.viewpager.widget.ViewPager;

import com.mardous.booming.util.Preferences;

import java.lang.reflect.Field;

/**
 * @author Christians M. A. (mardous)
 */
public class AlbumCoverViewPager extends ViewPager {

	private final CoverSlide slide = new CoverSlide();
	private VelocityTracker velocityTracker;
	/** Pixels per second, while a finger lets go of the cover. */
	private Float releaseSpeed;
	private boolean allowSwiping;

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
			scroller.set(this, new SlideScroller(context));
		} catch (ReflectiveOperationException e) {
			Log.w("AlbumCoverViewPager", "Covers slide as those of ViewPager", e);
		}
	}

	private class SlideScroller extends Scroller {

		SlideScroller(Context context) {
			super(context, slide);
		}

		@Override
		public void startScroll(int startX, int startY, int dx, int dy, int duration) {
			slide.start(dx, releaseSpeed != null ? releaseSpeed : slide.getSpeed());
			super.startScroll(startX, startY, dx, dy, CoverSlide.DURATION_MS);
		}
	}

	public void setAllowSwiping(boolean allowSwiping) {
		this.allowSwiping = allowSwiping;
	}

	@Override
	public boolean onTouchEvent(MotionEvent ev) {
		if (!allowSwiping) return true;
		if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
		velocityTracker.addMovement(ev);
		int action = ev.getActionMasked();
		if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
			return super.onTouchEvent(ev);
		}
		velocityTracker.computeCurrentVelocity(1000);
		// The pages move the other way than what is scrolled.
		releaseSpeed = -velocityTracker.getXVelocity();
		velocityTracker.recycle();
		velocityTracker = null;
		boolean handled = super.onTouchEvent(ev);
		releaseSpeed = null;
		return handled;
	}
}
