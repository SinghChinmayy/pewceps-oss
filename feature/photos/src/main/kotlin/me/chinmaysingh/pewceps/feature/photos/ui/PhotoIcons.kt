package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.annotation.DrawableRes
import me.chinmaysingh.pewceps.feature.photos.R

/**
 * Icons the photo screens need that are not in `PewcepsIcons` yet. They live here because `:core:ui` is a
 * different module; move them there when it is next opened.
 */
internal object PhotoIcons {
    @DrawableRes val PhotoCamera = R.drawable.ic_photo_camera
    @DrawableRes val AddPhotoAlternate = R.drawable.ic_add_photo_alternate
    @DrawableRes val ImageNotSupported = R.drawable.ic_image_not_supported
    @DrawableRes val LabelOff = R.drawable.ic_label_off
    @DrawableRes val Timer = R.drawable.ic_timer
    @DrawableRes val FramePerson = R.drawable.ic_frame_person
    @DrawableRes val CheckCircleFill = R.drawable.ic_check_circle_fill
    @DrawableRes val Notes = R.drawable.ic_notes
}
